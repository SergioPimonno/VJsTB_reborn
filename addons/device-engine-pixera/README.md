# PIXERA: JSON/TCP и фиксированные read RPC

Исследовательская библиотека `pixera-contract.jar`, version 0.0.0, Java 21,
Jackson из provided host. Не входит в reactor/classpath базы, не устанавливает
SDK, UI, provider, процессы или сетевые службы. Сокетов здесь нет.

## Контракт

Первичное основание — [Native API introduction](https://help.pixera.one/api/pixera-native-api-introduction-),
[API commands](https://help.pixera.one/api-commands) и
[Quick Start](https://help.pixera.one/api-quick-start-guide?kb_language=en_US),
проверенные 03.12.2026. Команды опубликованы для **26.2 R1**; это версия источника,
не обнаруженная версия подключённого устройства. Для другой версии нужны её
собственные API docs. `getApiRevision` возвращает ревизию API, не firmware.

`PxrFrames`: ASCII `pxr1`, uint32 little-endian длина payload в UTF-8 bytes
(без восьми байтов заголовка), затем payload. Обрабатывает разделение на любом
байте, объединённые пакеты и частичный следующий пакет. Отдельный JSON/TCP(dl)
с разделителем `0xPX` не поддерживается и не определяется автоматически.
Сам framer не валидирует JSON — это обязанность RPC decoder после сборки кадра.

Payload 1..262144 B, входной chunk <=65536 B. Количество возвращаемых кадров
ограничено байтами chunk, без искусственного ограничения coalesced-пакетов.
Неверный magic/размер и незавершённый кадр при EOF закрывают decoder; восстановление
в середине потока запрещено. Новый connection требует нового decoder.

`PixeraRpc` создаёт только пять фиксированных вызовов:

| Read | Метод |
|---|---|
| API_REVISION | Pixera.Utility.getApiRevision |
| LIVE_SYSTEMS | Pixera.LiveSystems.getLiveSystems |
| STRUCTURE | Pixera.LiveSystems.LiveSystem.getStructureJson |
| PERFORMANCE | Pixera.LiveSystems.LiveSystem.getPerformanceMonitoringValuesJsonEx |
| MONITORING | Pixera.Utility.pollMonitoring |

Без generic method names, управляющих вызовов, reset counters, subscriptions,
playback и пользовательского кода. Handle 0..2^53-1: производитель ограничивает
использование uint64 первыми 53 битами для точного представления double. Request
ID 1..2^53-1; response ID должен быть тем же целым числом. `handle` допускается
только у двух LiveSystem methods. PERFORMANCE требует непустой набор фильтров
`system,outputs,outputsIndividual,outputsTotal,unreal`, в фиксированном порядке.

JSON-RPC 2.0: result/error взаимоисключающие, null result остаётся успехом;
ошибка сохраняет integer code, message и data. Strict UTF-8, duplicate keys,
trailing tokens, depth <=24, число <=64 знаков/precision и |scale| <=1024,
строка <=131072 chars, ключ <=256, <=1024 элементов контейнера, <=8192 узлов.
Integer values сохраняются как Long, decimal — BigDecimal, без потери точности
handle и без смешения false/0/null/пустого массива. Деревья неизменяемые.
RPC error message <=1024. Escaped control characters в JSON strings разрешены;
отображение/логи должны отдельно экранировать строки, не исполнять их.

STRUCTURE/PERFORMANCE возвращают **JSON внутри строки**: только явный
`jsonObjectResult` делает второй parse с теми же ограничениями. MONITORING уже
возвращает JSON, повторно его разбирать как строку нельзя. Массив handles <=256,
уникален; само присутствие в getLiveSystems не подтверждает isConnected.

## Семантика будущего мониторинга

[pollMonitoring](https://help.pixera.one/en_US/api/poll-monitoring) возвращает
накопленные изменения конкретного persistent connection и очищает их после
чтения. Нужен **один общий владелец** connection/cache для всех потребителей.
Потерянный ответ нельзя считать воспроизводимым при повторном запросе;
после reconnect нужен новый baseline/generation. Пустой результат не означает
«всё исправно» или полный снимок состояния. HTTP не заменяет этот режим.
В документации пример result — массив subjects с name/entries; generated
placeholder string в Commands не является wire schema. Typed event mapping,
subscriptions, baseline и connection owner здесь ещё не реализованы.

[getStructureJson](https://help.pixera.one/control-workflows/monitoring-the-status-of-a-live-system-with-getstructurejson):
isConnected, enabled, active и doAutoBackup — разные признаки. doAutoBackup
означает настройку, не срабатывание резерва. Output fps нельзя автоматически
выдать за фактический render FPS. Нулевые значения не теряются. Структура зависит
от версии/ОС/hardware/config; объёмные structure-запросы не предназначены для
частого polling.

[Performance filters](https://help.pixera.one/en_US/control-workflows/performance-monitoring-with-getperformancemonitoringvaluesjsonex):
engine-поля доступны при открытом engine. JSON из иллюстрации не определяет
единицы и полную схему. До typed metrics нужны подтверждённые определения,
version/capability gates и fixtures/captures. Нет выдуманных CPU/GPU units,
health/backup-active/identity, модели или firmware из ревизии документа.

До transport/provider: версия и installed API docs, явный endpoint/port/NIC,
API access policy, ограниченный single-owner scheduler, deadlines/cancellation,
auth при наличии, stale/reconnect semantics и аппаратная квалификация нагрузки.
Никакого автоматического включения API или изменения сетевой конфигурации.

## Проверки и артефакты

24 адресных теста, 0 failures/errors/skips; `tools/addons/PixeraWireProbe.java`
выполняет код из собранного JAR: побайтовая сборка, точный 53-bit handle,
фиксированные filters и отклонение чужого ID. Сеть и оборудование не используются.
Размеры/SHA: `docs/device engine/PIXERA_WIRE_RECEIPT.json`. Канонический отчёт:
Obsidian `device engine/research/PIXERA_WIRE_2026-12-03.md`; статусы только DE-09
в трекере. Это read-contract library, не устанавливаемый аппаратный адаптер.
