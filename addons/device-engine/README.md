# Device Engine — локальный срез с симулятором

Два отдельных пакета: `device-engine` и `fixture-adapter`. Версия пакетов `0.0.0`
обозначает локальную разработку и не меняет версию AVE. Engine/SPI/адаптер не входят
в базовый JAR. Сетевые подключения, vendor SDK и связь со схемой отсутствуют.
Все данные помечены `simulation`; это не проверка реального оборудования.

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
Опрос и остановка выполняются вне EDT. Закрытие окна останавливает сессию.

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

Отключение на следующий запуск: тот же CLI, `<каталог> disable device-engine cascade`.
Откат: `<каталог> rollback`. Рабочий процесс не перечитывает selector: сначала
закройте тестовое приложение. Версии пакетов и данные пользователя сохраняются;
удаление старых версий и сетевой каталог в этот срез не входят.

Контракт и решения — в канонической Obsidian-папке `device engine`, указатель
`docs/device engine/README.md`. Назначения и статусы — только AI Agent Efficiency
Tracker. Этот README описывает воспроизводимое поведение, а не статус задач.
