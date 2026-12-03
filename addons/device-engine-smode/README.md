# SMODE: узкий контракт engine statistics

Исследовательская библиотека `smode-contract.jar`, пакет 0.0.0, JDK 21/Jackson
provided host. Без SDK, transport, UI, provider, registry, процессов и сети.
Не устанавливается в базу автоматически и не входит в её Maven reactor.

## Первичное основание

Официальная [страница API plugin](https://doc.smode.io/userGuide/troubleshooting/develop-your-own-api-plugin/)
по-прежнему сообщает об отсутствии опубликованной API documentation. Однако
[Companion guide](https://doc.smode.io/userGuide/tutorialsAndHow-Tos/connectionAndInteractivity/companion/)
описывает официальный модуль, включая чтение FPS/VRAM.

Проверен его [исходный код](https://github.com/bitfocus/companion-module-smodetech-smodelive/tree/9b376eb948148001e63942eba631a60ef254e881),
commit `9b376eb948148001e63942eba631a60ef254e881`, module 1.1.3, MIT,
Smode Tech указан maintainer в manifest. Это версия **Companion module**, не SMODE.
`src/smode_live.js` blob `54d5612c0c0376b1281eb3ab9e6572315ba0779e` вызывает
GET `/api/engine/stats` и потребляет numeric `fps`, `vram`, `vramMax` непосредственно
из response.data. `src/httpObject.js` blob `3f7101868fb48b508d28f177d8c55972c2fbda65`
подтверждает GET без params/body. AVE parser написан отдельно по этим фактам;
код Companion, Node runtime и его polling/control/TLS политики не включены.

Это узкое свидетельство реализации потребителя, а не полная схема сервера или
матрица версий SMODE. Исходник также обращается к `/api/live/status` и
`/api/live/softwareVersion`, но типы/полная семантика ответов здесь не квалифицированы,
поэтому они не входят в allowlist этой библиотеки и не дают identity/firmware.

## Данные

Разрешён только точный bodyless GET `/api/engine/stats`, без query/fragment/redirect
или управляющих URL. Сам `requireRead`/`decode` ничего не отправляет.
FPS сохраняется как полученное число. VRAM/VRAM max — **исходные числа с неизвестной
единицей**, без выдачи за bytes/MB/GiB. Единицы не найдены в проверенных источниках.
Локальная доля используется только при двух валидных числах, capacity >0 и
usage <= capacity; она отдельно помечена derived, не принята от устройства.
Wire `vramPC` игнорируется: в Companion это локальное вычисление, не подтверждённое
поле ответа. При некорректной паре исходные валидные числа сохраняются, доля unknown.

Нули наблюдаемые, missing/null/type-invalid/negative значения unknown, без
преобразования строк/boolean в числа. CPU/genlock/health/deviceTime не выводятся.
Non-200 отвергается с HTTP-кодом. Контракт не приравнивает API error к engine failure.
Bounds: 16 KiB, depth 8, string length 1024, number length/precision 64,
nonnegative double range и |scale| <=1024. Derived percent также ограничен scale,
без округления слишком малого числа в фиктивный ноль. Strict UTF-8/JSON,
duplicate keys/trailing tokens/root types проверяются.

## Доступ и следующий этап

[HTTP Server](https://doc.smode.io/reference/preferences/engine/other/http-server/index.html)
имеет адрес/порт, TLS/certificates и IP filters. На **Compose ON AIR штатно отключает
HTTP**. Это потеря источника API, не доказательство неисправности SMODE. Не менять
ON AIR ради мониторинга, не включать API автоматически, не ослаблять проверку TLS
и не копировать настройки чужого клиента. Системные/процессные данные могут идти
от отдельно установленного AVE Server Agent, независимо от этого источника.

До network/provider нужны конкретные SMODE edition/version, wire captures/schema,
единицы VRAM, product identity, auth/TLS/IP policy, baseline нагрузки и read-only
стенд. Контакты производителю и формы не отправлялись, оборудование не опрашивалось.
OSC sender документирован как настраиваемый элемент; готовая telemetry schema и
источники FPS/VRAM для него не подтверждены. Адреса сообщений не выдумывать.

## Проверки

`mvn verify`: 14 fixtures tests, 0 failures/errors/skips. Packaged
`tools/addons/SmodeStatsProbe.java`: FPS 59.94, VRAM unit unknown, derived 50%,
missing unknown. Hardware/network requests 0. Размеры/SHA —
`docs/device engine/SMODE_CONTRACT_RECEIPT.json`, техническое исследование —
Obsidian `device engine/research/SMODE_CONTRACT_2026-12-03.md`. Статусы только в
трекере DE-09. После доступного pure stats-среза далее PIXERA/LightAct по очереди;
SMODE transport ждёт перечисленной внешней квалификации.
