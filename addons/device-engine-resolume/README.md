# Resolume Arena/Avenue: контракт чтения

Отдельная исследовательская библиотека `resolume-contract.jar`, пакет 0.0.0,
JDK 21. Jackson предоставляется host, в JAR не упакован. Нет SDK/native dependencies,
transport, provider, UI, discovery, сетевых запросов или фоновых потоков.

По уточнению пользователя 03.12 основной сценарий Resolume — **с выключенным
вебсервером**. Этот API-модуль является опциональным дополнением по явному выбору;
базовый мониторинг машины/процесса планируется через отдельный AVE Server Agent.
Никакого автоматического включения/поиска/опроса API. Его недоступность не означает
отказ Resolume. Решение: Obsidian `device engine/decisions/ADR-003-resolume-webserver-optional.md`.

Зафиксирована официальная [OpenAPI](https://resolume.com/docs/restapi/swagger.yaml)
от 03.12.2026, info.version `0.0.1`, SHA-256
`101477c0b54f61451732e7a4f7174b2f1314a81fbbd3f847c66621bff211b64a`.
Это версия схемы, не Resolume. ProductInfo отдельно содержит Arena/Avenue,
major/minor/micro/revision; все части сохраняются как точные nonnegative int64.
Wire — другой API и данным профилем не принимается. Стабильного machine UID
в ProductInfo нет, продукт/версия не заменяют привязку устройства.

## Разрешённый обмен

Только bodyless GET `/api/v1/product`, `/api/v1/composition`,
`/api/v1/parameter/by-id/{id}`. Без query/fragment/кодированных или произвольных
путей. Команды WebSocket генерируются только как get/subscribe/unsubscribe по
проверенному ID, без set/reset/trigger/post/remove. Сам генератор ничего не отправляет.
Адрес WebSocket по документации — `/api/v1`, тот же явно настроенный webserver.

Композиция проецируется в десять выбранных параметров: name, highdetail, bypassed,
master, speed, **target** framerate, video width/height/opacity, tempo. Это настройки
композиции; target FPS не является текущим FPS, размеры не описывают физический
видеовыход, bypass не доказывает аппаратный отказ. CPU/GPU/genlock/температуры/
резервирование не выводятся. Отдельная host telemetry возможна другим модулем.

Параметры связываются по ID, не индексу слоя/колонки. Flat reply требует совпадения
ID и `/parameter/by-id/{id}`; список допустимых событий: parameter_get,
parameter_subscribed, parameter_update, parameter_unsubscribed. Последний — ACK,
не новое показание. WebSocket composition приходит напрямую, без придуманного
`composition_update` wrapper. Catalog sources/effects и thumbnail messages не
декодируются как показатели; будущий owner должен маршрутизировать их отдельно.

Форма сообщений сверена с [официальной документацией WebSocket](https://resolume.com/support/en/websocket-api)
и исходниками [parameter_container.js](https://github.com/resolume/arena-rest-example/blob/master/src/parameter_container.js)
(blob d7dac131381d421edbc983cc41c938135a0ed1bc),
[resolume_provider.tsx](https://github.com/resolume/arena-rest-example/blob/master/src/resolume_provider.tsx)
(blob 5e88d74c5aa7ef5595ad51d48d25d7a26b84e359).
Старый официальный GitLab README направляет в этот GitHub-репозиторий.

## Данные и границы

Raw values не умножаются на `view.multiplier`; suffix/display_units/multiplier
сохраняются отдельно. Ноль/false/пустая строка — значения. Отсутствие параметра,
значения, неверный valuetype/type или выход за заявленный min/max дают UNKNOWN
с null и причиной. Некорректный/дублированный ID отвергает композицию, чтобы не
привязать другой параметр к тому же показателю. Границы range включительные;
отрицательная скорость сохраняется, не обнуляется. Неизвестный display_units
сохраняется строкой, без интерпретации. Измеренное deviceTime не выдумывается.

Локальные resource bounds: 1 MiB JSON, nesting 32, number length 64, строки до
4096 при parsing и меньше в выбранных полях; <=1024 layers/columns, элементы object.
Для данного профиля оба массива требуются для распознавания composition. Числа
ограничены double range, precision 64 и |scale| <=1024 без преобразования в double.
ID и версии ограничены nonnegative signed int64, не double/JS number.
Strict UTF-8, duplicate keys/trailing JSON, некорректные surrogate/control chars
в публикуемых строках отвергаются. Non-200 HTTP всегда отвергает тело; 404 не
объявляется аппаратным unsupported, 401/403 не скрываются под пустым состоянием.

## Проверки и следующий этап

`mvn verify`: 28 synthetic tests (4 contract, 24 decoder). Fixtures содержат
выдуманную версию 7.99.0, это не утверждение о совместимости/выпуске Resolume.
`tools/addons/ResolumeContractProbe.java` проверяет packaged JAR с fixture-файлами.
Host/baseline не изменены. Размеры/SHA — `docs/device engine/RESOLUME_CONTRACT_RECEIPT.json`.

Pure state подписок реализован ниже. Network transport/Engine bridge сейчас не
наращиваются: основной сценарий должен обходиться без вебсервера (ADR-003).
Версия Resolume, включение и доступ к webserver, реальные wire captures/стенд —
отдельная квалификация только при явном выборе API-дополнения.
Installable ZIP/registration не созданы. Технические записи — Obsidian
`device engine/research/`, статусы/назначения — только трекер, задача DE-09.

## Pure subscription state

`ResolumeSubscriptions` не создаёт сеть/потоки. `retain(Field)` разделяет подписку
по текущему ID; последний lease отписывается. `opened()` даёт generation, данные
передаются через `accept(generation, bytes)`, команды забираются `drainCommands()`.
Сначала нужен raw composition. Неизменные ID при структурном снимке не пересоздают
подписки; изменённые получают отдельный subscribe, старый ID отписывается.
Ответы retired ID не обновляют новый параметр. ID не разрешается переиспользовать
для другого выбранного поля в пределах connection; новый connection очищает mapping.

Ожидание subscribe/unsubscribe ACK учитывает release/reacquire и смену ID. Update
до subscribe ACK не публикуется; baseline остаётся снимком composition, затем
принимается ACK. Для активного ID применяется порядок сообщений данного сокета:
API не даёт source timestamps/sequence для доказательства иных порядков.
`pendingAcknowledgements()` возвращает стабильные nonces, чтобы будущий owner мог
ввести дедлайны без продления чужими кадрами. Silence неизменного значения сама
по себе не делает его stale; связь/ACK/первый composition/liveness проверяет owner.

Disconnect/error делает кэш stale и очищает команды; старый generation игнорируется
до parsing. Snapshot сохраняет generation/revision происхождения старого значения.
Close отбрасывает unsent subscribe, сохраняет queued unsubscribe и добавляет
unsubscribe для active/уже переданных pending subscriptions, затем идемпотентен.
Владелец всё равно обязан закрыть реальный сокет; этот state его не имеет.
Bounds: 64 consumers, 32 pending/active remotes, 64 queued commands, 256 ID history
на connection. Нарушение protocol/limits требует закрытия connection.
Sources/effects/thumbnail пропускаются после bounded JSON parse и не освежают кэш.

19 lifecycle tests, вместе с contract/decoder — 47. Packaged
`ResolumeSubscriptionsProbe` проверяет shared leases, отсутствие churn при тех же
ID, rebind, поздний старый ответ, generation/stale и final unsubscribe. Ни один
тест этого этапа не подключается к пользовательскому webserver.
