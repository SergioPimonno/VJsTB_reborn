# Disguise: чтение состояния машин

Автономная исследовательская библиотека DE-09, локальная версия 0.0.0.
Не включена в базовый reactor/installer, не регистрирует provider/UI/SDK, не создаёт сокетов/потоков.
Runtime: Java 21 и Jackson из host (`ave.host.jar`), JUnit только для тестов.

Источники проверены 03.12.2026:

- [Session OpenAPI](https://developer.disguise.one/specs/session.swagger.json), `info.version=2.0.0`,
  SHA-256 `c9810c3bcca0a26fe3151f855898bd950b34d40c8927df2e7b769d3c6a6fba1f`.
  Это версия схемы, не квалифицированная версия Designer/firmware. Схема производителя в пакете не распространяется.
- [Status API](https://developer.disguise.one/api/session/status/) — форма health response.
- [Monitoring guide](https://developer.disguise.one/api/guides/monitoring/) — назначение показателей, выбор Live Update.
- [Error handling](https://developer.disguise.one/api/error-handling/) — HTTP и status.code нужно проверять отдельно.

## Контракт

`DisguiseContract.requireHealthRead` разрешает только точный `GET /api/session/status/health` без query/body/fragment.
Класс не отправляет запросов. Частый REST polling не реализован: для постоянного наблюдения официальный
guide рекомендует [Live Update](https://developer.disguise.one/api/session/liveupdate/).
Его выражения вычисляются в Designer; будущая read-only реализация должна использовать фиксированный перечень
object/property expressions, управлять subscription reference counts и исключать set/произвольный код.

`DisguiseHealthDecoder.decode(httpStatus, bytes)` возвращает immutable Result со Status и машинами.
HTTP 200 не означает успех при nonzero status.code. Недостающий код не заменяется нулём;
code/message/details сохраняются отдельно. protobufAny type_url/value остаются opaque: URL не открываются,
payload не исполняется и не декодируется в загружаемые типы. Поддержано message из примера Error Handling.

Машины различаются по точному `machine.uid`, имя/hostname не являются ключом. Duplicate/missing UID отклоняет весь batch.
`runningAsMachine` сохраняется отдельно; его наличие/отличие не превращается в «резерв отработал».
Отсутствующее status/поле даёт unknown, нулевой FPS остаётся observed. averageFPS/videoDroppedFrames/videoMissedFrames
по схеме — float; сохраняется исходное десятичное значение без округления в integer и без выдуманного frame delta.
Отрицательные и выходящие за float range значения отклоняются как policy данных.

Список states сохраняет name/detail/category/severity, без свёртки в boolean health.
Пустой список — наблюдаемый пустой список, не заключение «всё исправно»; отсутствующий/невалидный — unknown.
Category: connection/output/genlock/devices; severity: ready/warning/error/busy/offline по закреплённой схеме.
Неизвестный token сохраняется с unknown. В Monitoring guide есть `ok`, в OpenAPI — `ready`;
они намеренно не приравнены без проверки версии. unknownSeverity/unknownCategory также не становятся нормой.

Наши пределы: 256 KiB UTF-8/JSON, 64 machines, 128 states/machine, 32 details; depth 12, number length 64,
scale до 1024, ограниченные строки. Нет duplicate keys, trailing JSON, string/number coercion или непарных surrogates.
Превышение не обрезает сеть молча. Неизвестные дополнительные поля игнорируются в пределах общего body/depth limit.
Нет firmware/auth/endpoint auto-detection, timestamp/TTL, hardware genlock boolean, CPU/GPU/temperature inference.

## Проверки

```text
mvn -B -ntp -DargLine=-Djava.awt.headless=true verify
```

55 тестов: 37 health + 18 Live Update state. Envelope errors, false success, identity/duplicates, ноль/пропуск/float, severity conflict,
immutable output, malformed JSON/encoding и bounds. Все fixtures синтетические.
`tools/addons/DisguiseContractProbe.java` проверяет собранный JAR с тем же host classpath.
Библиотека не является устанавливаемым адаптером. Далее: WebSocket owner/Engine bridge,
затем qualification конкретного Designer/оборудования.

## Live Update state

`DisguiseLiveState` — чистая модель одной будущей WebSocket-сессии; сокетов и timers нет.
Пять фиксированных local presets: FPS, CPU, GPU profiler, GPU memory, process memory.
Object/property expressions заданы enum, внешних выражений/имён/remote interpolation и команды set нет.
Для CPU/GPU profiler unit оставлен неизвестным; MB для памяти соответствует имени ряда в документе.
Local monitor нельзя молча приписать произвольному UID машины из REST-списка.

`retain(preset)` возвращает закрываемый lease. До `opened()` никаких команд нет.
Владелец соединения передаёт возвращённое поколение в `accept(generation, bytes)`, отправляет `drainCommands()` по порядку
и закрывает реальный сокет после `close()`, ошибки protocol или disconnect. Сам state этого не делает.
`close()` оставляет финальные unsubscribe для известных активных IDs; без ID при незавершённом subscribe
освобождение серверной подписки зависит от закрытия WebSocket. Повторный close/lease close идемпотентен.

На preset приходится одна серверная подписка независимо от числа локальных consumers.
Последний lease освобождает её; release до ACK, reacquire до unsubscribe ACK и ранний valuesChanged обработаны.
Полный subscriptions list проверяется по точным object/property и уникальным IDs; refs не дублируются.
Reconnect меняет generation/IDs; старые значения stale до нового initial value, старые frames игнорируются до parsing.
Timestamp остаётся числом секунд от начала Designer session, не UTC. Старое messageTimestamp не затирает новое.
Отсутствие обновления само по себе не означает stale: API отправляет изменения, постоянное значение может молчать.
Liveness/heartbeat и таймаут ACK должны принадлежать будущему WebSocket owner.

Bounds: 32 consumers, 5 presets/элементов frame, 5 ранних unmapped values, 16 unsent commands,
256 использованных IDs на connection (затем требуется reconnect), 64 KiB JSON/depth 8.
Server error и malformed/mapping failure инвалидируют cache и требуют закрытия соединения.
18 lifecycle tests + compiled-JAR DisguiseLiveProbe; настоящих WebSocket/hardware tests пока не выполнялось.
