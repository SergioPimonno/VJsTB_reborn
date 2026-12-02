# Локальные шаблоны EDID, schemaVersion 1

`EdidTemplateStore` находится в отдельном EDID Manager JAR, использует reader
и уже имеющийся host Jackson 2.17.2. Новая runtime-библиотека не поставляется.
Конструктор и чтение отсутствующего каталога не создают файлов и потоков.
Потребитель сам передаёт каталог. EDID Manager передаёт `<AddonHost.dataDirectory>/templates`;
вкладка «Шаблоны» читает его при открытии или явном обновлении и использует общий
file worker панели. Форма происхождения, save/open/import/export подключены;
облачной синхронизации нет.

Один immutable JSON-файл `<uuid>.edid-template.json` содержит:

| Поле | Смысл |
|---|---|
| schemaVersion | 1 |
| id / createdAt | UUID в нижнем регистре / ISO Instant; сохраняются при импорте |
| metadata.title | Название, до 120 символов |
| metadata.scope / ownerLabel | PERSONAL или TEAM / заявленный автор или команда |
| metadata.manufacturer / model / port / deviceVersion | Явно указанный контекст; неизвестное помечается текстом «unknown» |
| metadata.mode | Описание режима, до 256 символов |
| metadata.origin | UNKNOWN, SYNTHETIC, CALCULATED, CAPTURED, OFFICIAL_DOCUMENT |
| metadata.source | Происхождение/ссылка/ревизия, до 2048 символов; это текст, а не адрес для автоматической загрузки |
| metadata.claim | UNVERIFIED, CALCULATED, VERIFIED_HARDWARE, OFFICIAL_DOCUMENT |
| metadata.evidence | Свидетельство заявленного уровня, до 4096 символов; обязательно для уровней кроме UNVERIFIED |
| sha256 | SHA-256 всех исходных EDID-байтов, lowercase hex |
| edidBase64 | Точные байты BIN, включая неизвестные расширения и ошибки |

Уровень проверки **заявлен автором**. Hash не аутентифицирует metadata, автора,
команду или прибор. Импорт не подтверждает совместимость. TEAM — метка происхождения,
не ACL, не принадлежность текущей команде и не серверная публикация.
SYNTHETIC/CALCULATED/UNKNOWN нельзя пометить VERIFIED_HARDWARE; официальный уровень
требует официального источника. Эти проверки находят противоречия, но не проверяют
достоверность самого свидетельства. Никаких встроенных «официальных» пресетов нет.

Операции: `save(metadata, document)`, `load(id)`, `list()`, `importFile(path)`,
`exportFile(id, path)`. Save даёт новый UUID; import сохраняет исходный UUID.
Существующий UUID/выходной файл никогда не заменяется. Запись через временный
соседний файл и move без replace; неудача убирает только собственный temp.
Изменение metadata означает новый шаблон, обновление существующего не реализовано.

Пределы: 128 KiB JSON, EDID до 32 KiB, глубина JSON 12, 1000 файлов на каталог.
Каталог читается без рекурсии. Проблемный файл показывается отдельной Problem,
не скрывает исправные записи и не удаляется. При превышении лимита каталог выдаёт
ошибку, не обрезает список молча. Квота проверяется перед записью; несколько процессов
могут одновременно достичь границы, это не глобальная транзакционная квота.
Duplicate/unknown JSON fields, trailing document, fractional schema, ordinal enum,
неподдержанная схема, неверные UUID/дата/metadata/hash/base64/структура EDID отклоняются.
Checksum ошибки самого EDID сохраняются с результатом checksPassed=false.

Прямые symlink-файлы/корень отвергаются; это не sandbox против изменения файлов
другим процессом с теми же правами. Импорт не использует metadata как путь/команду,
не скачивает source и не выполняет код. Документ не является подписанным контейнером.

Проверки: `EdidTemplateStoreTest` и `tools/addons/EdidTemplateProbe.java`.
Форма не выбирает verified/official автоматически: исходно UNKNOWN/UNVERIFIED,
неизвестные контекстные поля заполнены текстом unknown. Командный API требует
отдельного контракта, а не выдуманной регистрации singleton.
