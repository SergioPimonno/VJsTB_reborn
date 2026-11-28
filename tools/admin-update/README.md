# Пользовательские категории админки — 27.11.2026

Готовое приложение: `dist/AVE_ToolBox_admin/AVE_ToolBox_admin.exe` в репозитории клиента.
Исходники собраны из копии `C:/workspace/ave-admin-plan`; исходная папка
`C:/Development/ledscheme-admin` доступна сессии только на чтение и не изменялась.

Патч содержит категории, фильтрацию по выбранной команде, выбор категории при создании
оборудования и тесты. Старые подписи пресетов сохраняются. CATEGORY_LABELS меняет названия
встроенных разделов, EQUIPMENT_CUSTOM_CATEGORY задаёт пользовательские группы;
права USER/MODERATOR/ADMIN и принадлежность команде этим не меняются.

Для переноса исходников в доступной на запись сессии, из `C:/Development/ledscheme-admin`:

```powershell
git apply --check C:/Development/VJsTB_reborn/tools/admin-update/admin-categories.patch
git apply C:/Development/VJsTB_reborn/tools/admin-update/admin-categories.patch
```

Это файловый патч, без коммита и отправки на сервер. `source-hashes.json` фиксирует
исходные и новые версии. Если проверка не проходит, сначала сопоставить изменения.
Полный прогон админки: 123 теста, 0 ошибок/падений/пропусков;
журнал `testbuild/full-plan-admin-tests.log`.
