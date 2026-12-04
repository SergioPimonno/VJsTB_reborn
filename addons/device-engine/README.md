# Device Engine — локальный срез с симулятором

## Явно настроенные серверы

Опциональный `ave-server-agent` добавляет цели из приватного файла
`<dataDirectory>/monitoring-targets.json`, прочитанного при инициализации Engine.
Формат и pairing — в README пакета адаптера. ConfiguredAdapterProvider проверяет
параметры без сети/чтения секретов. Каталог выдаёт только ID/название/источник;
`monitoring.retain` принимает только известный targetId. Установка и чтения
ничего не запускают; один общий Registry соединяет всех потребителей.
Отсутствующий/выключенный адаптер не загружается и не добавляет цели. Ошибочная
конфигурация возвращает configurationError, симулятор остаётся доступным.
Изменение файла/выключение адаптера применяется при перезапуске Engine; runtime
disable Engine закрывает зависимых потребителей. Окно симулятора показывает
только fixture; реальные цели видны в Live System Monitor/Device Manager.

Базовый модуль `device-engine`, отдельный `fixture-adapter` и опциональные адаптеры.
Версия пакетов `0.0.0`
обозначает локальную разработку и не меняет версию AVE. Engine/SPI/адаптер не входят
в базовый JAR. Установка и чтение общего кэша не запускают подключения.
Fixture помечен `simulation`; реальные источники сохраняют собственный sourceKind.

Собрать из корня существующего репозитория после сборки отдельного host:

```powershell
python tools/addons/build_device_engine.py --output testbuild/device-engine/packages-NEW
```

SDK берётся из `testbuild/device-engine/led-scheme-test.jar`. Папка результатов
должна быть новой: байты установленной версии неизменяемы. Архивы содержат
`package.json`, JAR, README и локальное лицензионное уведомление; внешние
`*.asset.json` содержат SHA-256, инвентарь и размеры. Ничего не публикуется.

Установить оба архива одной транзакцией в **отдельный тестовый каталог**:

```powershell
java -cp testbuild/device-engine/led-scheme-test.jar com.vjstb.ledscheme.addon.PackageInstaller testbuild/device-engine/run-NEW/addons install testbuild/device-engine/packages-NEW/device-engine-0.0.0-any-any.zip testbuild/device-engine/packages-NEW/device-engine.asset.json testbuild/device-engine/packages-NEW/fixture-adapter-0.0.0-any-any.zip testbuild/device-engine/packages-NEW/fixture-adapter.asset.json
```

Перед запуском host указать `-Dave.addons.dir=<этот каталог>` и отдельные
`-Dave.data`, `-Dave.addons.dataDir`, `-Duser.home`. В меню «Инструменты» открыть
«Device Engine — симулятор», затем «Запустить симуляцию». До нажатия сборщик не
запускается. Окно и `deviceEngine.status/devices/snapshot` читают общий кэш.
Операции доступны через существующие HTTP/MCP host с токеном `read`.
Опрос и остановка выполняются вне EDT. Окно владеет отдельной арендой сессии:
его закрытие не останавливает других потребителей. Последняя аренда закрывает
адаптер и удаляет устройство из общего снимка; история событий — отдельный слой.

Потеря связи сохраняет последнее значение с `quality=stale`. Неизвестные и
неподдерживаемые параметры остаются `null` с причиной. Полученный `false` остаётся
`false`. При неостановившемся адаптере Engine требует перезапуск, не создавая
второй сборщик. Симулятор не проверяет поведение реальных зависших SDK.

SPI дополнен необязательным `profile()` (протокол, версия, заявленное основание,
модели/прошивки) и `Sample.identity` (фактические model/firmware). Старый
трёхаргументный конструктор Sample и default profile сохранены для прежних
бинарных адаптеров. Пустые allowlist означают отсутствие ограничения в профиле,
а не подтверждение совместимости. Metadata и capabilities копируются при start;
чтение снимка не вызывает factory/SDK. Snapshot содержит adapter metadata,
model/firmware и источник прошивки каждого поля; новая схема сохраняет чтение
прежних снимков без этих дополнительных свойств.

Смена deviceId, известной модели/прошивки или потеря известной identity в сессии
останавливает дальнейший опрос до явного stop/start. Последние значения остаются
stale с прежним происхождением. Несоответствие allowlist отвергает образец до
публикации. Поздняя ошибка после timeout не заменяет исходную причину отказа.
Профили — декларации адаптера, а не аппаратная квалификация. Размер metadata,
наборов capability и scalar values ограничен до публикации.

Внутренний `PollingDomain` позволяет нескольким EngineRuntime разделять один
планировщик и ограниченный пул workers. Ресурсы появляются при первой сессии,
освобождаются после последней; каждая сессия сохраняет последовательность
connect/poll/close. Отмена Future не означает завершения SDK: закрытие ждёт
фактического возврата вызова. Неудачная остановка запрещает новые сессии домена,
не прерывая соседние; отложенное закрытие сохраняется. Пределы задаются владельцем,
проверен сценарий 50 синтетических сессий с 4 workers и 1 scheduler.
`DeviceRegistry` связывает устойчивый deviceId с каноническим непрозрачным endpoint
и локальным credential profile ID. Одинаковые запросы разделяют collector; конфликт
device/endpoint/adapter/profile отклоняется до соединения. Секреты и endpoint не
попадают в телеметрию. Первый sample проверяется против запрошенного deviceId.
Общий immutable snapshot и status питают окно и HTTP/MCP. Чтения не вызывают I/O.
До первой аренды и после последней Engine не имеет потоков. После неудачного close
binding остаётся в ERROR, новые сессии блокируются до перезапуска. Вызов lifecycle
из callback запрещён; callback может читать кэш и ставить короткое уведомление.
Реестр исключает дубли только внутри данного Engine, а не в сторонних программах.

Другой установленный пакет читает этот же кэш через host SDK:
`host.addonServices().orElseThrow().open("device-engine", "telemetry", 1)`.
Методы `read("status", Map.of())` и `read("snapshot", Map.of())` возвращают
асинхронный immutable JSON; подписка сообщает об изменении кэша вне EDT.
Такие чтения не создают аренду мониторинга. Подписку и handle закрывает потребитель;
host отзывает забытые ресурсы при его отключении и все handles при отключении Engine.
Новый пакет требует capability `addon-read-services.v1`; прежний host отклонит его
при проверке манифеста. Read-сервис не содержит команд подключения или записи.

Отдельный service `monitoring` v1 публикует cached `targets`. Явный
`handle.retain(Map.of("targetId", "fixture:controller-1"))` асинхронно создаёт
аренду симулятора; возвращённый host AutoCloseable освобождается вне EDT.
Требуется capability `addon-resource-leases.v1`. Установка, open/subscribe/read
ничего не запускают. Host отзывает аренду при закрытии потребителя/публикации;
поздний результат после timeout/close закрывается на factory worker.
Публичных HTTP/MCP-команд start/stop и произвольных аппаратных targets нет.

Отключение на следующий запуск: тот же CLI, `<каталог> disable device-engine cascade`.
Откат: `<каталог> rollback`. Рабочий процесс не перечитывает selector: сначала
закройте тестовое приложение. Версии пакетов и данные пользователя сохраняются;
Удаление из установленного набора: `<каталог> remove <id> [cascade]`.
Без cascade операция откажет при обязательных потребителях, включая выключенные;
с cascade удаляется весь зависимый набор одной транзакцией. Приватные данные
сохраняются. JAR/SDK остаются в неактивном кэше версий для rollback и не загружаются.
Очистка этого кэша и сетевой каталог в этот срез не входят.

Контракт и решения — в канонической Obsidian-папке `device engine`, указатель
`docs/device engine/README.md`. Назначения и статусы — только AI Agent Efficiency
Tracker. Этот README описывает воспроизводимое поведение, а не статус задач.

Adapter.ports() — optional cached descriptors после poll, без дополнительных I/O.
Port содержит стабильный ID, label, явную role и semantic→field ID; неизвестные
данные передаются обычными Field quality. Engine валидирует unique IDs, ссылки
на поля текущего sample и лимиты (256 портов/32 метрики). Descriptor и кэш immutable.
Старый adapter получает default empty list, прежние Sample constructors не менялись.
Новый fixture использует прежний Sample и не требует вызова ports старым Engine.
Отсутствие descriptors не означает отсутствие физических портов. receiverCount
никогда автоматически не превращается в cabinetCount, ready не означает active.
