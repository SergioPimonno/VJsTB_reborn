# Disguise → Device Engine

Отдельный исследовательский адаптер `disguise-liveupdate`, версия пакета `0.0.0`.
Зависит от JDK 21, API ядра Device Engine и библиотеки `device-engine-disguise`;
Jackson предоставляется host. Новых SDK и нативных библиотек нет. Зависимости не
встраиваются в JAR адаптера. Автоматической регистрации provider, UI и фонового
запуска при загрузке классов нет; подключение начинается только через `connect`.
Исходники находятся в основном репозитории AVE_TB, отдельного клона нет.

## Контракт

`Configuration` требует явный `deviceId`, непустой набор фиксированных local
presets, TTL кэша 1–60 s и явную маркировку simulation. `websocket(endpoint, policy)`
принимает только явно выбранный director/solo endpoint через ограниченный клиент
Disguise. DNS, discovery, перенаправление на hostname другого участника и повторное
подключение не выполняются. `Connector` позволяет проверить мост fixture-источником.

Локальные Live Update messages не содержат стабильного UID, модели машины или
версии Designer. Поэтому идентичность — явная логическая привязка `provisional`
(либо `fixture`), `model`/`firmware` остаются null. Адрес, имя preset и версия
OpenAPI не используются вместо аппаратной идентичности. Profile описывает
документированный контракт; это не матрица проверенных версий Designer.

Поля `local.fps`, `local.cpu`, `local.gpu`, `local.gpu_memory`,
`local.process_memory` создаются только для выбранных presets. Ноль сохраняется.
Неизвестные/отсутствующие показания — null с причиной, а не исправное состояние.
Единицы FPS/MB следуют исходному контракту; CPU/GPU не получают придуманного `%`
или `ms`. Порты, genlock, резервирование и доступность видео из этих графиков не выводятся.

## Время и жизненный цикл

`poll` читает согласованный immutable `DisguiseLiveClient.View`, без сетевого
запроса. Engine `receivedAt` и `ageMs` относятся к сбору этого локального кэша.
Для каждого preset отдельно сохраняются `.changeSeconds` и `.messageSeconds`
от начала сессии источника. Повторный сбор не изменяет эти значения. `deviceTime`
остаётся null: относительные секунды нельзя выдавать за UTC.

Неизменное значение может не присылаться повторно. Его действительность держится
на connection/ACK/heartbeat контракте; TTL Engine ограничивает задержку локального
сбора, а не время последнего изменения графика. Потеря соединения, ошибка клиента
или STALE из старого поколения отвергают весь новый sample. Engine сохраняет
предыдущий sample как stale; точная причина доступна у клиента, Engine использует
свой общий `adapter_read_failed`. Проверка liveness не доказывает исправность медиа.

`DeviceRegistry` разделяет один collector между потребителями одной явной
привязки. Предпоследний lease не отключает его, последний закрывает клиента,
отправляет доступные unsubscribe и освобождает сокет/потоки. Lifecycle запускается
в рабочем потоке. Отмена до подключения не открывает клиент, после открытия
закрывает его; отменённый результат не публикуется. Повторный close идемпотентен.

## Проверки и сборка

Сначала собрать `device-engine-disguise` и ядро Engine, затем `mvn verify` здесь
(JDK 21; host JAR указан в `pom.xml`). 12 адресных тестов проверяют границы
идентичности, zero/unknown, относительное время, cancellation, stale и shared leases.
В библиотеке источника — ещё 68 тестов (health 37, state 18, WebSocket 13).
`tools/addons/DisguiseAdapterProbe.java` запускается с собранными JAR Engine,
Disguise, adapter, Manager и host; fixture helper `LoopbackWebSocket.java`
компилируется отдельно. Проверяет настоящий loopback WebSocket → Engine →
ManagerData, два lease/одну подписку, фрагменты, обновление 0→59.94, 50 cache reads,
unsubscribe при последнем release и отсутствие оставшихся рабочих потоков.

Реальный Designer/авторизация/совместимость версий требуют отдельного стенда.
Installable ZIP и включение в менеджер модулей пока не созданы. Размеры и SHA
сохраняются в `docs/device engine/DISGUISE_BRIDGE_RECEIPT.json`; базовый host не изменён.
Технические результаты — в Obsidian `device engine/research/`, статусы задач —
только в AI Agent Efficiency Tracker, карточка `AVE-DE-09-20261202`.

Источники: [Live Update](https://developer.disguise.one/api/session/liveupdate/),
[мониторинг](https://developer.disguise.one/api/guides/monitoring/),
[sessions/director](https://developer.disguise.one/api/guides/working-with-sessions/).
