# LightAct: Public API v1 system contract

Исследовательская библиотека `lightact-contract.jar`, version 0.0.0, Java 21,
Jackson provided host. Нет SDK, native, sockets, provider, UI или процессов;
вне reactor/classpath базы. Собранные bytes никуда не отправляются.

## Источник и совместимость

[Официальный API manual](https://docs.lightact.com/api/lightact-api) проверен
03.12.2026 через Markdown URL из индекса производителя `llms.txt`.
SHA-256 сохранённого manual:
`a6687566da9a9de3b63447871ea7faae93cd50df9fe944c8638fed8a51ed0737`.
Он описывает API v1 для **LightAct 4.18+**, JSON-RPC 2.0, WS `/api`, HTTP POST
`/api` и raw TCP; default port 9899, примеры адресованы loopback. Наличие manual
не означает открытого LAN endpoint или известной политики доступа.

Пример hello внутри manual сообщает lightactVersion 4.1.0, что расходится с
заявленным порогом 4.18. Parser сохраняет reportedVersion буквально, не исправляет
его и не использует fixture для объявления совместимости. Нужна проверка
конкретного установленного релиза. API version, software version и sessionId
раздельны; sessionId не является device UID или firmware.

## Реализация

Три фиксированных операции: `system.hello`, `system.ping`, `system.performance`.
Hello регистрирует API client/согласует версию, поэтому это не stateless read;
метод только кодируется, никакой регистрации на сервере библиотека не делает.
Client fixed `AVE_TB_Device_Engine/0.0.0`, apiVersion 1, pluginId отсутствует.
Ping/performance без params. Request ID ограничен локально 1..Integer.MAX_VALUE,
не смешивается с LAId объектов (vendor описывает их как uint32).

Hello decoder требует negotiated API 1, supported list с 1 без дублей (<=16),
непустые bounded version/session strings. Control chars/unpaired surrogates
не допускаются. Ping проверяет ответ API, не работу видео, выходов или sync.
Performance извлекает шесть независимых чисел:

| Wire field | Смысл/единица |
|---|---|
| fps | полученный engine FPS, FPS |
| frameTimeMs | полученное время кадра, ms |
| ramUsedMb | исходное значение памяти процесса |
| ramPeakMb | исходный пик памяти процесса |
| systemRamTotalMb | исходный объём RAM системы |
| systemRamAvailableMb | исходная доступная RAM системы |

Для четырёх RAM полей manual даёт суффикс `Mb`, но не формальное определение
bytes/decimal MB/binary MiB. Сохраняются raw числа, unit null; перевода в bytes
и проценты нет. FPS не вычисляется из frameTimeMs/target refresh; поля не
подменяют друг друга. Нет придуманных CPU/GPU/genlock/health/deviceTime.
Ноль наблюдаемый; missing/null/negative/type-invalid дают unknown с причиной,
без строковых преобразований. Числа не обрезаются до ожидаемого диапазона.

Envelope: exact integer ID, JSON-RPC 2.0, result/error exclusive, result object.
RPC error code/message сохраняются отдельно, ошибка не становится нулевым stats.
Strict UTF-8/duplicate keys/trailing tokens, payload 16 KiB, depth 8, string
1024, number length/precision 64, |scale| <=1024, неотрицательный finite-double
диапазон показателей. Returned metrics map immutable. Неизвестные поля не
отображаются и не исполняются.

`system.describe` **не расширяет allowlist**: vendor example помечает
`timeline.play` как mutates:false при описании Start playback. Эти metadata
нельзя использовать для допуска команд. Playback/save/delete/outputs writes
не входят в библиотеку, generic RPC нет.

## Следующий этап и нагрузка

Manual указывает исполнение команд на **main thread LightAct**. Следующий
transport должен иметь одного владельца, ограниченную частоту/очередь, deadlines,
cancel/close, stale cache и измерение влияния на кадр. Пока частота не измерена,
нет основания включать постоянный polling. Никакого API auto-enable/discovery,
открытия firewall или подмены системного источника AVE Server Agent.

Pub/sub описывает variable.changed, timeline.state/time, output.changed,
layer.changed, но не performance topic. Подписку `system.performance` не
выдумывать. Raw TCP section описывает streaming/CRLF в тестовой утилите,
но это не полная формальная framing спецификация для нового parser.
Transport/auth/TLS/bind/access policy и живые captures требуют квалификации.

Для более ранних версий остаётся настраиваемый
[OSC sender](https://docs.lightact.com/osc-and-midi/sending-osc) и
[Get performance node](https://docs.lightact.com/node-reference/node-reference/layout-nodes/miscellaneous-node-category/get-performance).
Последний в тексте имеет только output types Integer/Float; этого недостаточно
для готовой telemetry schema. Нужны version-specific node outputs, явные address,
types/index/units, период и source binding. OSC-настройки проекта не меняются.

## Проверки

16 fixture tests, 0 failures/errors/skips; packaged `LightActSystemProbe.java`
проверяет handshake, FPS/frameTime, unknown/memory semantics и API ping. Никакой
сети/оборудования. SHA/размеры — `docs/device engine/LIGHTACT_CONTRACT_RECEIPT.json`;
технический отчёт — Obsidian `device engine/research/LIGHTACT_CONTRACT_2026-12-03.md`.
Задачи/статусы остаются в трекере DE-09; это не устанавливаемый hardware adapter.
