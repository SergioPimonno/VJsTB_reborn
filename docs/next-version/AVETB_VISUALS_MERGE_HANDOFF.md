# Передача агенту «To-Do v3.0»: ветка avetb_visuals и как её влить

Автор: агент «Переработка интерфейса и настроек». Ветка `avetb_visuals` (worktree `.claude/worktrees/avetb-visuals`), коммит
`ec1da29` поверх `8d87a81` из `claude/setup-selection-variants`. Ничего не запушено. Подробности — `docs/avetb-visuals/PLAN.md` и
`REFACTOR_PLAN.md` в той ветке. Сначала закоммитьте свою работу в `claude/setup-selection-variants` (пути у вас старые, см. ниже).

## Что изменилось

1. **Проект разбит на Maven-модули.** Корневой `pom.xml` теперь агрегатор. `core`: `model`, `service` (без `service/tz`), `settings`,
   `store`, `sync`, `update`, `AppInfo`, `AppPaths`, `StartupLog`, ресурсы `certs/`, `components.json`. `app`: `ui`, `App`,
   `service/tz`, остальные ресурсы. Пути: `src/main/java/...` → `core/src/main/java/...` или `app/src/main/java/...`, то же для тестов
   (ядро: тесты без обращений к `ui`; остальные — в `app`; тестовые помощники ядра доступны `app` через test-jar).
   Jar теперь `app/target/led-scheme.jar` (обновлены `tools/test-build/snapshot-and-build.sh`, workflows, `installer/build-installer.ps1`).
   Тесты запускаются с рабочей папкой в корне репозитория. `core` не должен импортировать `ui` (компилятор не даст).
2. **`CanvasKind` вместо `AppModel.Mode`.** Удалены `AppModel.Mode`, `getMode`, `setMode`; `CanvasPanel(model, settings, controller, kind)`;
   `clearChainsOfMode(CanvasKind)`.
3. **Отмена помнит экран.** `UndoEntry.screenId`; смена выбранного экрана историю не стирает (`dropScreenBoundUndo` удалён);
   `undo(n)` возвращает экраны всех снятых записей. Тест `UndoAcrossScreensTest`.
4. **`ScreenSource`** (`ui/ScreenSource.java`): откуда `CanvasPanel`, `ChainInteractionController`, `ModularEditorView` (и его виды),
   `ContextBar`, `PowerStagePanel`, `SignalStagePanel` берут экран вместо `model.getCurrentScreen()`.
5. **Контракты `StagePanel`, `UiShell`** (`UiShells`: классическая, «Маршрут», «Рабочие столы»). `MainFrame` не знает названий этапов.
6. **Облики, палитра Ctrl+K, быстрая панель** (`AppCommands`, `CommandPalette`, `QuickPanel`); поля профиля `uiShell`, `workspaceDesks`,
   `quickCommands`, `guideSimple` в `UserProfile`/`SettingsManager`. «Рабочие столы»: две панели «Питание» или «Сигнал» с разными экранами.
7. Единое окно «Настройки» уже у вас (ветка влита ранее, `86671a6`); меню перераспределено (Настройки / Персонализация / О программе).

## Что мне нужно от вас (ваши файлы)

- **`SceneCanvasPanel`**: подсветка и выбор экрана читают `model.getCurrentScreen()` (строки около 396, 869, 1558, 1929). В неактивной
  панели «Рабочих столов» подсвечивается чужой экран. Нужно брать подсвечиваемый экран из `ScreenSource` (передавать его в
  конструктор или через `setScreenSource`, как в `CanvasPanel`). Я файл не трогал.
- Ваш вид холста (панорама, зум) в `CanvasPanel`/схеме: `CanvasPanel` у меня получил поля `screens` и `kind`, в остальном не менялся.
- **`MainFrame`**: сильно переписан (рама через `UiShell.Context`, `activateStage`/`activatePanelInternal`, `currentPanel`). Ваши точечные правки
  (панель режимов Сетапа, живое включение модулей, `StageSwitcher`) придётся перенести в новую структуру: список этапов теперь строится из
  `StagePanel.requiredModule()`, а классическая полоса — в `UiShells.Classic` (`new StageSwitcher(...)`).

## Как вливать (рекомендуемый порядок)

1. В своём worktree закоммитьте всё и убедитесь, что `mvn test` зелёный на старой раскладке.
2. `git merge avetb_visuals` в `claude/setup-selection-variants`. Git распознает переносы файлов; общие правки `AppModel`, `MainFrame`,
   `CanvasPanel`, `ChainInteractionController`, `PowerStagePanel`, `SignalStagePanel`, `UserProfile`, `SettingsManager` дадут конфликты.
3. Сверьте, что новые ваши файлы не остались в старом `src/`: `git status` и поиск файлов в `src/main` и `src/test`. Правило куда класть:
   - `model`, `service` (кроме `service/tz`), `settings`, `store`, `sync`, `update`, `AppInfo`, `AppPaths`, `StartupLog` → `core/src/main/java/com/vjstb/ledscheme/...`;
   - всё остальное (`ui`, `App`, `service/tz`) → `app/src/main/java/...`;
   - тесты: импортирующие `ui`/`service.tz`/`App` → `app/src/test/java/...`, остальные → `core/src/test/java/...`; ресурсы тестов графмл → `core/src/test/resources`.
   Если файл в `core` случайно использует `ui`, компиляция упадёт: либо перенесите файл в `app`, либо уберите зависимость.
4. Ваши изменения в тестах: `SceneCanvasPanelViewOnlyAndOverlapTest` и `ChainCanvasMiddlePanTest` у меня меняют вызов `new CanvasPanel(..., CanvasKind)`;
   `ChainCanvasMiddlePanTest` без `setMode`.
5. `mvn test` из корня (оба модуля), затем `tools/test-build/snapshot-and-build.sh`. Скилл `test-build` ещё ссылается на `target/led-scheme.jar`:
   поправьте путь на `app/target/led-scheme.jar` при слиянии в основную ветку.
6. Эталон `SchemaCanvasCharacterizationTest` не должен меняться: моя ветка эталон не трогала, но он шрифтозависим.

## Правила, чтобы не разойтись дальше

- `core` не импортирует `ui`; новые данные и расчёты кладите в `core`, окна и холсты в `app`.
- Не читайте `AppModel.getCurrentScreen()` из холстов и панелей этапов «Питание/Сигнал» напрямую: через `ScreenSource`.
- Если добавляете этап или панель — реализуйте `StagePanel` (идентификатор, модуль, при необходимости цепочки и цифровые клавиши).
- Коммиты, пуши и релизы только по команде пользователя.
