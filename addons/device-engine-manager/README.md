# Device Manager

Отдельный модуль AVE_ToolBox. Код связывает ссылки схемы и сетевого плана с явно
выбранной физической identity и adapter ID. Ни имя, ни IP, ни linkedSchemaNodeId
не считаются подтверждением тождественности. Две ссылки можно явно связать с одним
deviceId; новый локальный ID создаётся только по действию пользователя.

`DeviceBindings` даёт неизменяемые модели и проекцию на `ProjectReadView.Snapshot`.
Удалённая ссылка остаётся в локальных данных для явного исправления; новая похожая
ссылка не наследует её устройство. Дублированный source ID считается неоднозначным.

`BindingStore` хранит отдельный JSON для пары projectId/sceneId в приватном
`AddonHost.dataDirectory()/bindings`. Имя файла — hash пары, IDs не становятся
частями пути. В проект, общую библиотеку, телеметрию, настройки Engine и секреты
запись не производится. Чтение отсутствующего хранилища не создаёт каталог.

Запись принимает свежий host snapshot, ожидаемый context (включая generation)
и revision файла. Перед вызовом потребитель обязан получить свежий snapshot через
свой ProjectReadView с ожидаемым context. После смены контекста результат нельзя
применять к новому окну/сцене. Сохранение выполняется вне EDT: OS lock, сверка revision,
сброс временного файла и atomic move. При конфликте нужно обновить список, а не
повторять сохранение с новой revision автоматически. Повреждённые или более новые
форматы не заменяются пустыми данными.

DeviceManagerAddon добавляет одно окно через существующий AddonManager.
До открытия окна не создаются listeners/workers/UI. ManagerSession получает
асинхронный project snapshot и Engine telemetry v1, а локальные файлы читает/пишет
на одном ограниченном worker. Закрытие отзывает handles/подписки и pending futures.
Таймер существует только в окне и перечитывает общий кэш; сборщик Engine не запускается.
JAR не включён в host или Engine. Установочный пакет зависит от device-engine и
capabilities project-context.v1/project-devices.v1/addon-read-services.v1,
project-network-preview.v1 и addon-resource-leases.v1.

Порты проекта и показатели устройства отображаются раздельно: их нумерация не
сопоставляется без явного mapping. Вкладка физических портов использует только
Engine descriptors, semantic→field ID. Назначение, primary/backup role, backupFor,
ready/active и receiverCount независимы; по имени поля/разъёма ничего не выводится.
Ready/active — отдельные значения;
null/unknown/unsupported не превращаются в false/0. Локальная отмена привязки
по Ctrl+Z не вызывает undo проекта и не перезаписывает правки другого окна.
Явный start/stop использует Engine monitoring v1: список targets читается без
соединений, retain создаёт только аренду конкретного доступного target. В этом
срезе доступен установленный fixture-adapter, произвольных endpoint/IP/секретов
запрос не принимает. Повторный start окна идемпотентен; закрытие и смена контекста
освобождают только его ресурсы. Общий collector продолжает работать для остальных.
Закрытие окна ставит bounded cleanup на его worker, не блокируя EDT.
Сетевой NetworkCanvasPanel остаётся в host. ProjectReadView.renderNetwork() передаёт
только bounded PNG, context/revision, а штатный renderer рисует изолированную копию
сцены. Вкладка «Сетевой план» вписывает его изображение по содержимому. AppModel,
JPanel и команды редактирования между пакетами не передаются. Изображение обновляется
при изменении проекта или явном «Обновить», не на каждом cache tick. Capability:
project-network-preview.v1. Существующий ping этим модулем не изменяется и не дублируется.

Формат BindingStore v2: device binding содержит PortLink(groupId, 1-based index,
physicalPortId, projectRole, physicalRole). Старый v1 читается без записи; при первой
явной правке сохраняется исходная immutable .v1-<revision>-<SHA>.bak и записывается v2.
Прежний Manager отклоняет v2: для отката данных восстановить соответствующую v1 backup
вместе с прежним пакетом. Изменённые роли/группа/количество делают mapping неактивным;
дубли слота или физического ID отвергаются. Запись/Undo используют общую revision
device binding, expected project context и свежий Engine epoch. Новый выбор другого
устройства начинает без соответствий прежнего устройства.

Руководство по окну: [GUIDE.md](GUIDE.md). Сборка ZIP после Maven verify:
`python tools/addons/build_device_manager.py --output testbuild/device-engine/manager-packages-NEW`.

Проверка: `mvn -Dave.host.jar=<путь к host JAR> verify` в этом каталоге.
`tools/addons/DeviceBindingsProbe.java` проверяет логику с настоящим AppModel
из собранного host на отдельном синтетическом проекте без показа окон.

Сервис `bindings` v1: read `snapshot` без аргументов возвращает JSON-compatible
schemaVersion/state/projectId/sceneId/bindingRevision/bindings/ageMs/ttlMs.
Строки: sourceKind/sourceId/deviceId/adapterId/ports/portsValid. Только уникальные
существующие ссылки; некорректные port mappings не публикуются. Первый retain `{}`
запускает один локальный collector BindingStore; последний release останавливает.
Чтение/subscribe без retain не создают файлов, project view или worker. Аппаратный
monitoring при этом не запускается. Приватный каталог остаётся у Manager.

Сетевой вид использует project-diagrams.v1 с координатами размещений. NetworkState
вычисляет свежесть из того же Engine snapshot и monotonic возраста; только явные
свежие port.link/backupActive отмечают потерю связи/активный резерв. Read-only overlay
не меняет проект и не зависит от JAR Monitor. Старый preview API оставлен совместимым.
