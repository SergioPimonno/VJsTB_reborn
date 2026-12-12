# Внешний API — подключение, превью и экспорт

Для ИИ-агентов, n8n/Zapier, скриптов и CI. Устройство и план — [`PLAN.md`](PLAN.md).

## Необязательная надстройка комплектации компании

Отдельно устанавливаемый `company-equipment.jar` добавляет окно
«Инструменты → Комплектация компании» и операции `equipment.*` в HTTP/MCP.
Без установленного пакета этих операций нет. Агент обнаруживает их через
capabilities / `agent.operations`; состав функций зависит от установленного пакета.

`equipment.catalog.import` загружает плоский отчёт для поиска и составления
потребности; `equipment.snapshot.import/refresh` принимает полноценный снимок
проекта 1С. Затем используются search и draft.create/get/check/update/resolve/export.
Права прежние: read, write, export. У черновика отдельная `draftRevision`;
scene `baseRevision` для операций надстройки не передаётся, сцена и undo не меняются.

В режиме catalogue отсутствующие склад, проект, единицы и доступность остаются
неизвестными (null). Исходные остатки справочные, дубли строк сохраняются.
Нельзя закрывать вопросы `resolvable:false` обычным подтверждением инженера.
Excel предназначен для ручной работы; бронь и запись в корпоративную 1С отсутствуют.

Для portable API-билда пути надстройки задаются параметрами JVM
`ave.addons.dir` и `ave.addons.dataDir`, чтобы пакет и его данные были отдельными
от основной установки. Обновление JAR требует перезапуска. Сборка с
`TESTBUILD_UPDATE_EXE=0` только подготавливает JAR; действующий app-image
заменяется после штатного закрытия приложения.

## Включить

1. Модуль «Внешний API» включён (Настройки → Модули; установщик ставит его по умолчанию).
2. Настройки → **Внешний API** → «Включить внешний API», порт (по умолчанию `18765`) → «Применить».
3. «Создать токен»: имя (кто пользуется) и права — `read` всегда, `write` (правка проектов), `export` (файлы).
   Значение показывается **один раз**; в `<каталог данных>/api/config.json` хранится только SHA-256.

Пока API работает, `<каталог данных>/api/endpoint.json` содержит `url`, `port`, `pid` (без токена) — по нему клиенты
находят запущенное приложение.

## Запросы

При подключении агента сначала получите capabilities: поле `agent` указывает стартовый вызов
`agent.bootstrap`. Затем загрузите `agent.preferences.get` для профиля инженера. Bootstrap выдаёт инструкцию,
живой каталог функций и библиотек; `agent.operations` — их точные параметры, `agent.guide` — полный справочник.
MCP сообщает тот же порядок в `initialize.instructions`. Правила инженера сохраняются между агентами в
локальном профиле через `agent.preferences.set/delete`; детали и пример — [`AGENT_API.md`](AGENT_API.md).

Все ответы — JSON `{"ok":true,"result":…,"revision":N}` или `{"ok":false,"error":{"code","message"},"revision":N}`.

```bash
curl http://127.0.0.1:18765/api/v1/health
```

```bash
curl -H "Authorization: Bearer $AVE_TOKEN" http://127.0.0.1:18765/api/v1/capabilities
```

```bash
curl -X POST -H "Authorization: Bearer $AVE_TOKEN" -d '{"params":{}}' http://127.0.0.1:18765/api/v1/ops/model.state
```

```bash
curl -X POST -H "Authorization: Bearer $AVE_TOKEN" -d '{"params":{"count":1},"baseRevision":42}' http://127.0.0.1:18765/api/v1/ops/model.undo
```

| Путь | Токен | Что |
|---|---|---|
| `GET /api/v1/health` | нет | жив ли API |
| `GET /api/v1/capabilities` | любой | версия, модули, операции с JSON Schema параметров, права вызывающего |
| `GET /api/v1/journal` | read | последние 200 вызовов |
| `POST /api/v1/ops/{name}` | право операции | тело `{"params":{…},"baseRevision":N}`, оба поля необязательны |

Коды ошибок: `unauthorized` (401), `missing_scope`/`bad_host`/`browser_origin` (403), `unknown_operation`/
`module_disabled` (404), `revision_conflict`/`invalid_state` (409), `invalid_argument`/`bad_request` (400),
`model_busy` (503 — в приложении открыто модальное окно или идёт долгая операция).

## Правила для клиентов

- Правка внутри сцены = один шаг отмены «API: …» в окне; ошибка откатывает её целиком. Создание проекта/сцены
  не отменяется; изменение типа/сетки экрана очищает историю (это указано в описаниях операций).
- Передавайте `baseRevision` из предыдущего ответа: если пользователь (или другой клиент) успел что-то поменять,
  правка получит 409 — перечитайте состояние.
- Отмена в приложении действует только на **текущую сцену**.
- `project.duplicate {projectId,name}` создаёт полную независимую копию проекта, сохраняя выбор инженера.
  Внутренние id и ссылки переназначаются, облачная привязка сбрасывается; библиотека и медиафайлы остаются
  общими ссылками. Копия проекта, как создание проекта, не отменяется сценовым Ctrl+Z.
- Для создания сцены без переключения окна передайте `scene.create {projectId,name}`. `scene.duplicate`
  принимает необязательный targetProjectId. Имя/описание/порядок — project.update и scene.update;
  project.get читает свойства и упорядоченный список сцен. project.delete/scene.delete — локальное удаление,
  не архивирование; удаление текущей цели сбрасывает её выбор и undo.
- Геометрию отдельных ячеек читайте через `screen.cabinets.get`, меняйте пакетами `screen.cabinets.update`.
  Добавление/сдвиг слева или сверху меняют индексы сетки; используйте id и перечитывайте результат.
- `screen.settings.update` меняет монтаж, частоту/битность, примечания и метку. Группы и порядок —
  `screen.groups.*` и `screen.reorder`. `screen.duplicate` повторяет UI-команду: новый шаблон сетки без цепочек
  и размещений; для полной копии используйте scene.duplicate/project.duplicate.
- `scene.screenDefaults.update` настраивает только будущие экраны; resetFields сбрасывает выбранные поля.
  `screen.create` берёт тип/монтаж из defaults, если они не переданы явно. Defaults не входят в Ctrl+Z:
  перед правкой сохраните get для явного восстановления.
- Монтаж проверяйте через `screen.rigging.get`, `screen.floor.get`, `screen.structure.get`: они возвращают
  расчёты и предупреждения, которых нет в общем check.scene. Соответствующие update настраивают и пересчитывают
  модель, `screen.floor.cells.set` правит отдельные рамы пола. Эти операции не меняют mountType автоматически.
- Ручной конструктив — `screen.structure.manual.set`, `tower.*`, `pose.update`, `attach/detach/arrange`,
  `cells.set` и `group.check`. У башен индексы могут меняться после удаления/переноса; у деталей индекс относится
  к столбу (два столба на ручную башню). Читайте определения и диапазоны в agent.operations и справочнике.
- Браузерные страницы не обслуживаются (запрос с `Origin` → 403), принимается только `Host` 127.0.0.1/localhost.
- Приёмные карты и БП: `screen.modules.get` читает назначения, порядок, места и проверки;
  `screen.receivers.*`/`screen.powerSupplies.*` назначают MANUAL/AUTO, снимают и меняют место.
  Задетое назначение заменяется целиком, поэтому проверяйте report.orphaned и цепочки после замены.
  `screen.receivers.order` и `screen.modules.numbering.update` управляют выходами и шаблоном модулей.
  Лимиты, fallback 1×1 и нумерация ответа описаны в справочнике; успешный вызов может вернуть предупреждения расчёта.
- Точные ручные маршруты: сначала `chains.units`, затем `chains.create/update`, результат — `chains.get`.
  Доступны delete/split/merge, фазы/цвет и явное acknowledge. Автоцепочки и clear учитывают приёмные карты и БП.
  Подтверждение перегруза — отдельное решение инженера; агент не должен использовать его для сокрытия предупреждений.
- Контроллеры: `controller.assembly` даёт шаблоны и лимиты для cardOrder; `controller.get` — реальные карты,
  пулы и порты. До replace прочитайте replacement.preview; reorder/delete сохраняют физическое расключение
  оставшихся контроллеров. Резерв — `controller.backup.set`, `controller.cardBackup.set`, `signal.portBackup.set`.
  Сквозные/локальные порты от 1, poolIndex от 0. Для экранов используйте только Ethernet-выходы.
  Снимайте структурный резерв перед заменой, затем назначайте заново по новой комплектации; resetWiringIfShort
  разрешает потерю маршрутов и не должен включаться агентом автоматически.

Проекционные плоскости редактируются через `surface.*`: list/get, create/update, projectors.set, duplicate/delete,
groups.* и преобразования fromScreens/toScreen. Они отдельны от LED-экранов; их id подходит для canvas.place
и screen.render в режиме mask. Для явной потери LED-деталей или проекторов при преобразовании предусмотрены
discardEngineering/discardProjectors. Размеры/маски и справочник проекторов описаны в AGENT_API.md.

## Без окна (CI, серверы)

```bash
AVE_ToolBox --api-new-token "CI" --scopes read,write
```

```bash
AVE_ToolBox --headless --workspace D:\ci\workspace.json --scopes read,write
```

Из jar: `java -jar led-scheme.jar --headless …`. Первая строка stdout — `{"url":…,"pid":…,"workspace":…}`; порт —
любой свободный (или `--port N`). Токен — сохранённые токены пользователя и/или переменная `AVE_API_TOKEN` (временный,
права из `--scopes`). Рядом с `workspace.json` используется свой `library.json`. Проект по умолчанию headless не откроет,
пока запущено приложение с включённым API (два процесса писали бы один файл) — подключайтесь к API приложения.

Для фоновой проверки с параллельной работой пользователя задавайте отдельные `--workspace`, каталог данных
`-Dave.data=<папка теста>` и `--export-dir <папка экспорта>`. Не выбирайте сцены в рабочем окне ради теста.
Готовый автономный прогон, без дополнительных Python-пакетов:

```text
python tools/api/smoke-background.py --jar app/target/led-scheme.jar --java java --output testbuild/api-smoke
```

Нужен JDK 21: скрипт создаёт синтетическую библиотеку, запускает отдельный скрытый headless-процесс со случайным
локальным портом/токеном, собирает экран 2×3, расключает, создаёт канвас, получает PNG через HTTP/MCP и экспортирует.
В конце останавливает только свой процесс. Данные, PNG и `report.json` остаются в уникальной папке теста.

## Пультовая

room.catalog возвращает библиотечные ref и габариты в сантиметрах. Создайте room.create, добавьте оборудование
room.add, точные блоки в кофр ставьте через room.rack.preview → room.rack.place. room.get включает расчёт и
предупреждения. Отмена содержимого — room.undo/redo, общая с ручным редактором; model.undo не применять.
Во время ручного перетаскивания room_busy требует дождаться завершения жеста. Создание/имя/копия/удаление
раскладок не отменяются этой историей; удаление можно предварить отдельной копией. Полные параметры — AGENT_API.md.

## Контент и маппинг

Создайте mapping.create с mode=FEED/DIRECT/FULL_FRAME, настройте mapping.rects.set или mapping.autoLayout.
Затем content.layers.create: sceneId, sourcePath (абсолютный локальный медиафайл), projection=MAPPING,
mappingId, fit и параметры времени. content.layers.reorder принимает полный порядок снизу вверх.
Перед проверкой кадра вызовите content.source.get с layerId: PREPARING означает подготовку видео, ERROR —
причину недоступности. content.render {sceneId,screenId,timeSec} возвращает PNG/MCP image без воспроизведения
в окне. Не готовый активный источник вызывает content_source_unavailable; прозрачный кадр без активных слоёв
нормален. Полные параметры, время/trim/loop и единицы участков — в справочнике AGENT_API.md.

## Раскладка 3D без переключения окна

`stage3d.create {sceneId,name}` создаёт раскладку со всеми экранами/плоскостями. Через `stage3d.placements.update`
задайте `edits:[{screenId,xMm,yMm,zMm,yawDeg,visible}]`: X вправо, Y вверх, Z к зрителю; позиция — центр нижнего края.
`stage3d.get {sceneId,layoutId}` возвращает геометрию, проверки и ещё не размещённые цели. Добавить новые цели
в существующий вид можно явно через `stage3d.sync`. Камеры: frame рассчитывает ракурс, create сохраняет его,
activate копирует его в lastCamera для следующей загрузки вида. Это не управление текущим окном инженера.
Получение 3D-картинки пока не открыто; полный контракт — в разделе «Раскладки и камеры 3D» справочника.

## Превью и файлы

`screen.render` принимает `screenId`, `mode` (mask/power/signal) и необязательные `maxWidth`/`maxHeight` (32–2048).
`canvas.render` — `sceneId` и `canvasId`, `schema.render` — `sceneId` и `sheetId` из `schema.sheets`.
HTTP возвращает PNG в base64 `data`, MCP — нативное изображение; эти операции требуют только `read` и не пишут файлы.

Для файлов включите токену `export`. В окне «Внешний API» выберите **«Папка экспорта…»** (по умолчанию
`<данные>/api/exports`), либо передайте `--export-dir` при headless-запуске. Операции не принимают произвольные пути.
Каждая создаёт отдельный каталог и возвращает его путь, список файлов, размеры, SHA-256 и предупреждения.

```json
{"params":{"screenId":"<id>"}}
```

Это тело для `POST /api/v1/ops/export.mask.png`. Для канваса передайте `sceneId` и `canvasId` вместо screenId.
Остальные операции: `export.spec.xlsx`, `export.afterEffects`, `export.resolume`, `export.novaLct`,
`export.screen.png`, `export.schema.png`. Полная таблица — [AGENT_API.md](AGENT_API.md).
Обрезка требует `allowCrop:true`; NovaLCT без цепочек — `allowUnwired:true`, сложный/модульный —
`allowExperimental:true`. Рендер и запись работают со снимком данных вне потока интерфейса.

## ИИ-клиенты (MCP)

Мост встроен в приложение — ставить Python и писать свой сервер не нужно. Инструменты MCP = операции из
`capabilities` (`scene.get` → `scene_get`), с описаниями и схемами параметров. Сначала: приложение запущено,
«Внешний API» включён, токен создан.

**Клиенты с HTTP-транспортом** (Claude Code и др.) — напрямую в приложение:

```bash
claude mcp add --transport http ave-toolbox http://127.0.0.1:18765/api/v1/mcp --header "Authorization: Bearer <токен>"
```

**Клиенты, которые запускают сервер процессом** (Claude Desktop, Codex, Cursor…) — `--mcp`: процесс находит
запущенное окно по `endpoint.json` и пересылает ему запросы. Путь — к exe установленной программы (тестовый билд:
`C:\Development\VJsTB_reborn\testbuild\AVE_ToolBox_test\AVE_ToolBox_test.exe`).

Codex (`~/.codex/config.toml`):

```toml
[mcp_servers.ave-toolbox]
command = 'C:\Program Files\AVE_ToolBox\AVE_ToolBox.exe'
args = ["--mcp"]
env = { AVE_API_TOKEN = "<токен>" }
```

Claude Desktop (`claude_desktop_config.json`):

```json
{ "mcpServers": { "ave-toolbox": {
    "command": "C:\\Program Files\\AVE_ToolBox\\AVE_ToolBox.exe",
    "args": ["--mcp"],
    "env": { "AVE_API_TOKEN": "<токен>" } } } }
```

Без окна над отдельным файлом проекта: `args = ["--mcp", "--workspace", "D:\\ci\\workspace.json", "--scopes", "read,write"]`
(токен не нужен — процесс запускает сам пользователь).

**ChatGPT в браузере** до `127.0.0.1` не достаёт: ему нужен публичный HTTPS-адрес (туннель). Это значит открыть
управление программой в интернет — пока не поддерживается.

**Токен** — секрет: не вставляйте его в переписку с ИИ (чат может стать публичной ссылкой), только в конфиг клиента.
Засвеченный токен отзовите в «Внешний API» и создайте новый.

## n8n

HTTP Request node: Method `POST`, URL `http://127.0.0.1:18765/api/v1/ops/<операция>`, Authentication — Header Auth
(`Authorization: Bearer <токен>`), Body JSON `{"params":{…}}`. Исходящие вебхуки и SSE-события — фаза 5.

## Вывод пультовой

Прочитайте room.list/get, затем room.render с view PLAN, ELEVATION, RACKS_FRONT или RACKS_TOP.
room.spec возвращает текст; export.room — PNG и specification.txt. Передайте sceneId/layoutId;
style PRINT даёт печатное оформление без смены темы приложения. Полные параметры/ограничения — AGENT_API.md.

## Транспорт

transport.get/calculate → transport.counts.set → sections.add/plan.set → autoPlace или placements.set.
Все записи требуют baseRevision из последнего ответа; пока ручной транспортный редактор открыт, получите
transport_busy. После записи прочитайте checks/remaining и transport.render; export.transport выдаёт PNG.
Полный набор параметров, области бюджета и ограничения — AGENT_API.md.

## Менеджер сети

Читайте network.get и network.addresses, затем задавайте сети, devices, attachments и links.
Записи требуют текущую сцену и baseRevision; Ctrl+Z для этого раздела отсутствует.
network.schema.preview/import переносит группы из блок-схем; network.render даёт PNG/MCP image,
export.network — PNG/JPG/WEBP/PDF. Это проектная топология: команды не меняют ОС и не запускают ping/scan.
Подробные правила многосетевых устройств, удаления и маршрутов — AGENT_API.md.

## Отдельная сборка API при параллельных ветках

Для текущей API-итерации используйте testbuild/AVE_ToolBox_API_test/AVE_ToolBox_API_test.exe в главном репозитории.
У неё собственный portable-каталог data. Общий AVE_ToolBox_test.exe и led-scheme-test.jar могут заменяться
другими ветками; они не являются стабильным указателем на эту API-итерацию.
Для сборки из next-version: TESTBUILD_JAR=/c/Development/VJsTB_reborn/testbuild/led-scheme-api-test.jar,
TESTBUILD_APP_NAME=AVE_ToolBox_API_test; затем штатный tools/test-build/snapshot-and-build.sh.
TESTBUILD_RUNTIME_IMAGE необязателен: путь к уже собранному runtime позволяет переиспользовать его при
создании app-image. Без параметров сохраняются прежние общие пути. Сборка не означает перезапуск приложения.

## Курсоры подключённых агентов

В API-тестовом билде включён модуль «Курсоры агентов»: Сетап и блок-схемы показывают цветные курсоры
реальных подключений. Режим — Настройки → Внешний API → Курсоры агентов. Один токен даёт один курсор;
нескольким независимым агентам назначайте разные имена/токены штатным окном доступа.
При новом подключении агент читает agent.bootstrap и передаёт публичные этапы через agent.presence.
Без этой команды видны реальные вызовы, но приложение не угадывает обдумывание между ними.
Новый код применяется после обычного открытия обновлённой API-копии; автоматически приложение не перезапускается.


### Форма экрана и общий 3D (29.11.2026)

`screen.path.get` возвращает траекторию, утверждённые углы, реальные `leftEdge`/`rightEdge`, положения колонок и пределы типов кабинетов.
`screen.path.preview` — чтение без изменений, `screen.path.approve` — тот же расчёт с сохранением, `screen.path.clear` — возврат прямого экрана.
Все принимают `sceneId`, `screenId`; preview/approve также `path`:

```json
{"start":{"x":0,"z":0},"segments":[{"kind":"BEZIER","controls":[{"x":700,"z":600},{"x":1300,"z":-600}],"end":{"x":2000,"z":0}}],"angleStepEnabled":true,"angleStepDeg":0.5,"radiusStepEnabled":true,"radiusStepMm":150}
```

Координаты округляются до 0.1 мм. LINE не имеет controls; ARC имеет одну точку на дуге; BEZIER — 1..30 управляющих точек (всего минимум 3 вместе с концами). До 128 участков. При двух включённых шагах приоритет угла. `fitted` содержит отклонение и предупреждения; физический край может отличаться от целевой кривой из-за размеров и ограничений кабинетов.

`screen.curve.update`: `curveType=FLAT/CONCAVE/CONVEX`, **либо** `radiusMm` (всегда мм), **либо** `cabinetAngleDeg` (градусы). В отличие от старого `screen.structure.update`, это отдельная настройка формы без пересчёта опор. Для совместимости старое сочетание `screen.structure.update {curveByAngle:true,curveRadiusMm:5}` теперь преобразует 5° в радиус; используйте явное `curveAngleDeg` в новых клиентах. Частичная правка без величины не переинтерпретирует сохранённый радиус. Не копируйте весь объект settings из GET в UPDATE: передавайте только изменённые поля.

`screen.assembly.attach.preview` возвращает позу призрака; `screen.assembly.attach` принимает те же `referenceScreenId`, `toRight`, `interiorAngleDeg`, `towardViewer` и утверждает стыковку. Для утверждения используйте `expectedRevision`, полученный при предпросмотре. Стандартная проверка версии предотвращает утверждение устаревшего призрака.

Операции формы доступны независимо от модуля 3D-сцены и наземного конструктива, включая AVM. Сохранение автоматически обновляет общую сборку и существующие 3D-раскладки, одна отмена охватывает привязанные экраны. Для FLOOR траектория вертикального изгиба неприменима. В library.cabinets доступны nullable `maxConcaveAngleDeg` / `maxConvexAngleDeg` (0..180°): null — неизвестно, 0 — жёсткий стык.

Пол в общей 3D-сборке и экспорте использует горизонтальные кабинеты и рассчитанные рамы, ножки, стаканы и зубы. Габариты API и проверки пересечений учитывают физическую глубину пола и высоту каркаса. Высота ножек и толщина плитки остаются визуальными константами существующего редактора пола, не паспортными размерами.
