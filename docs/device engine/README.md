# AVE_TB Device Engine — точка входа

[Краткая HTML-сводка: инструменты и назначение](OVERVIEW.html).
[Глобальное правило текстов интерфейса](../USER_INTERFACE_TEXT_POLICY.md).

Задачи и приёмка: [AI Agent Efficiency Tracker](http://127.0.0.1:8946/),
существующий проект **AVE_TB**, поиск **[Device Engine]**.
Второй проект с тем же репозиторием не регистрируется.

Рабочие чаты Codex: отдельный **AVE_TB_Device_Engine**, projectId
`2d6d3f78-e20c-4467-ae2a-fa62ebba41ff`. Все его исполнители учитываются
по правилам CODEX_PROJECT.md в канонической документации.

Каноническая документация, решения, исследования, changelog и handoff:
[device engine](<C:/Users/serj-/Desktop/Личное/Разработка/Dev/LED_Scheme/device engine/README.md>).
В Obsidian: Личное → Разработка → Dev → LED_Scheme → device engine.
Это локальное хранилище; удалённому агенту передавать выбранные документы явно.

Технические доказательства: `DEVICE_REGISTRY_RECEIPT.json` — общий кэш и аренды;
`PROJECT_CONTEXT_RECEIPT.json` — асинхронный host-контекст, lifecycle и сборка.
Сами исследования находятся в канонической папке, статусы задач здесь не копируются.

Обязательный контракт: отдельно докачиваемые опциональные пакеты; у неустановленного
модуля отсутствуют SDK, UI, фоновые процессы и загрузка runtime. Проверять зависимости,
совместимость, размер базы и каждого пакета. Подробности — ADR-001 в указанной папке.

Resolume (уточнение пользователя 03.12.2026): основной сценарий — с выключенным
webserver, системные/процессные данные через отдельный AVE Server Agent. REST/WS
только опционально по явному выбору, без автоматического enable/discovery/probes;
недоступность API не означает отказ Resolume. Actual FPS не подменять target FPS
или частотой монитора. Решение для DE-09/15/17 —
[ADR-003](<C:/Users/serj-/Desktop/Личное/Разработка/Dev/LED_Scheme/device engine/decisions/ADR-003-resolume-webserver-optional.md>),
свидетельство `RESOLUME_SUBSCRIPTIONS_RECEIPT.json`. Очередь 001→018 сохраняется.

Рабочий цикл: Graphify find → impact → tests_for → адресные тесты → ревью.
Локальная интеграционная проверка и команды установки/удаления/отката:
[INTEGRATION_CHECKS](../../tools/addons/INTEGRATION_CHECKS.md).
`PackageInstaller remove <id> [cascade]` исключает модуль из установленного
набора на следующий запуск. Приватные данные и неактивный кэш версий сохраняются
для отката; этот кэш не попадает в базовый установщик и не загружается.
Сверять commitSha с checkout; не выдавать старый граф за текущий.
Для межрепозиторных связей доступен Graphify workspace
`249aaba6-5909-48c9-b491-0be91944e40e`: VJsTB_reborn + ledscheme-model +
ave-toolbox-components. Проверять commit конкретного member; fingerprint workspace
не является Git HEAD. Локальные непушенные Device Engine коммиты в граф не входят.
Отдельного Device Engine репозитория нет. Подробности — канонический GRAPHIFY_WORKFLOW.md.

После организации пользователь 02.12.2026 разрешил постепенно выполнять план,
включая реализацию и отдельные тестовые сборки. Стенда нет: работа по коду и
симуляциям. Статусы не копировать в Obsidian или старый To-Do.
Затем пользователь прямо разрешил локальный коммит после каждой выполненной задачи
и непрерывное продолжение плана без промежуточных подтверждений. В коммит включать
только проверенные изменения этой задачи; пуш/релиз требуют отдельного поручения.
Порядок уточнён: закончить начатую offline-часть EDID, затем строго по 001→018;
000 — служебная организация. Номера стоят в названиях, прежние task ID сохранены.
Пропуск допускается для недоступных стендовых/внешних проверок с явным блокером
и непроверенными критериями в трекере. Удобство независимой ветки не меняет очередь.
Ранее подготовленный R&D-план v1.0 предоставлен пользователем из Downloads,
полностью прочитан и сохранён в sources канонической документации.
Его прежние инструкции о начале аудита и синхронизации To-Do заменены текущим запросом.

Первый локальный срез: `addons/device-engine/README.md`, отдельный
`addons/device-engine-fixture/`, инструменты `tools/addons/build_device_engine.py`,
`DeviceEngineProbe.java`, `measure_packages.py`. Не входят в Maven reactor базы.
Тестовый host: `testbuild/device-engine/led-scheme-test.jar`.
Конкретные сборка, базовый установщик, пакеты и откат — `INTEGRATION_RECEIPT.json`.
Каноническое описание проверок и ограничений — `research/IMPLEMENTATION_S0_2026-12-02.md`
в Obsidian. Реализация симулятора не означает поддержку реального оборудования.

Автономные библиотеки вне classpath базы: `addons/device-engine-novastar-coex`
(декодирование fixtures), `addons/device-engine-snmp` (ограниченный GET transport),
`addons/device-engine-edid` (чтение BIN/HEX). Их README описывают точные границы;
наличие библиотеки не означает установленный пакет или проверенный прибор.

EDID Manager: `addons/device-engine-edid-ui/README.md`, сборщик `build_edid_manager.py`
и `EdidManagerProbe.java` в `tools/addons/`. Отдельный UI/reader-пакет без зависимости
от Engine; offline BIN/HEX, сравнение и точный export. Headless/packaged проверки
и границы — `research/EDID_MANAGER_2026-12-02.md` в канонической документации.

Протокольное исследование 02.12.2026: `research/PROTOCOL_ACCESS_2026-12-02.md` в канонической документации. Зафиксированы версии/доступы/лицензии 15 групп; контрольные суммы документов — [receipt](PROTOCOL_RESEARCH_RECEIPT.json).

Signal Inspector: `addons/device-engine-signal-ui/README.md`, отдельный пакет
UI + checker/codec, без Engine/SDK/сети. Локальный JSON-профиль и расчёт через
VideoTimingCalc; источники ограничений в таблице. Проверки и размеры —
`research/SIGNAL_UI_2026-12-03.md` в канонической документации и [receipt](SIGNAL_UI_RECEIPT.json).
