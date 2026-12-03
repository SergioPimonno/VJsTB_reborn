# Brompton Tessera: контракт чтения

Исследовательская библиотека DE-08. Отдельный модуль вне Maven reactor и базового установщика.
Не регистрирует provider, UI, HTTP/MCP-операции или службы. Неиспользуемый модуль не создаёт ресурсов.
Явно созданный `TesseraHttpClient` владеет HTTP client/executor, запрос отправляется только вызовом read; обязателен close.
Локальная версия 0.0.0 не является релизом AVE_ToolBox.

Источник: [официальный Tessera IP Control API 3.5.2 r2](https://dl.bromptontech.com/tessera/docs/TesseraIPControlAPI3_5_2_r2.pdf),
20.06.2025, страницы 4–7, 64–70. SHA-256 документа:
`38b5cae325063c297e0fd0217d67b73ce94010fe49e144679af20fb3a6ec7079`.
Документ не распространяется в пакете. SDK и бинарники производителя не используются.

## Контракт

`TesseraContract.identity()` разрешает только processor-type, serial-number, software-version.
`forProfile(type, "3.5.2")` задаёт документарный профиль одной модели: m2/s4/s8/t1/t8/sx40.
Это не заявление о прохождении стендовых испытаний. Иное значение firmware/model требует отдельной квалификации.
Профиль не доказывает личность удалённого прибора: будущий адаптер сверяет фактические ответы перед чтением датчиков.

28 фиксированных путей охватывают идентификацию, название проекта, часы/uptime, вентиляторы и температуры.
Пути датчиков ограничены моделями из таблиц документа. `fan/status` означает активность вентилятора,
не его исправность. Значения часов и uptime сохраняются строками: timezone/счётчик секунд не выдумываются.
Датчики не дают количество кабинетов, состояние LED-цепи или работу резервирования.
Динамические видеовходы пока исключены: нужны подтверждённые номера портов для выбранной модели/проекта.

`requireRead(method, rawTarget, bodyBytes)` возвращает разрешённый `Field`. Передавать в транспорт именно `Field.target()`.
Допускается только точный GET фиксированного leaf path без query, fragment и body.
Документированный GET с `?set=` пишет настройки — поэтому запрещены любые параметры, PUT, actions,
branch listing/help, нормализованные/percent-encoded пути и устаревшие примеры `input/active/refresh-rate`.
Наличие allowlist не заменяет запрет redirects и проверку endpoint в будущем транспорте.

`TesseraDecoder.decode(field, httpStatus, bytes)` принимает один JSON leaf response вида `{"speed":0}`.
Предел — 16 KiB, строгий UTF-8/JSON, depth 4, number length 64, ровно один ключ,
без повторов, trailing tokens и приведения строк к числам/boolean. Числа проверяются как BigDecimal;
строки ограничены 128 Unicode code points, управляющие символы и непарные surrogates отклоняются.
Абсолютный scale BigDecimal не выше 1024, чтобы очень малая экспонента не обходила предел скаляра Engine.
Это наши ограничения обработки, не обещания производителя.

`OBSERVED` сохраняет `false` и `0`; пропуск, null, неправильный тип, неизвестный enum остаются `UNKNOWN`.
Все 10 документированных `response-code` различаются; только явный `Not supported` даёт `UNSUPPORTED`.
`Path not found` не превращается в «не поддерживается». HTTP status сохраняется отдельно;
успешное значение принимается только при 200. Неизвестный текст ошибки не копируется в логи.
Поле `sourcePath` сохраняет происхождение. Timestamp, freshness, reconnect и backoff принадлежат Engine/адаптеру.

## Сборка и проверки

Java 21, Maven окружения проекта:

```text
mvn -B -ntp -DargLine=-Djava.awt.headless=true verify
```

Jackson предоставляется локальным host JAR (`ave.host.jar`), не копируется в библиотеку.
Runtime требует JDK 21 и совместимый host Jackson; JUnit test-only. Проверено с изолированным Device Engine host
SHA-256 `9bc5a2b533991f5040bc579de016b045d1f245626db04b59814e378a98c004db`.
`target/tessera-contract.jar` — research library, не устанавливаемый пакет. Не копировать в пользовательский addons.

66 проверок: семантический read allowlist, профиль моделей/firmware, точные числовые границы,
false/zero/null, ошибки протокола, UTF-8/Unicode, ресурсные пределы и неоднозначный JSON.
В том числе 8 проверок реального HTTP client на loopback: query/body boundary, redirect, размер chunked body,
полный timeout тела, close/cancellation, запрет content encoding, неразрешённого endpoint и глобального proxy.
Все файлы `src/test/resources/synthetic/` и inline-примеры составлены вручную, это не захват ответов прибора.
`tools/addons/TesseraContractProbe.java` проверяет уже собранный JAR с host classpath.

`TesseraHttpClient` принимает явный разрешённый IPv4 endpoint, использует прямой HTTP/1.1 без redirects,
auth/cookies/global proxy. Полный timeout запроса 1..1000 ms, включая body. Тело ограничено во время чтения,
нет распаковки Content-Encoding и собственных retry. Внутренние reconnect JDK ограничиваются deadline запроса.
Close отменяет запрос и ждёт завершение HTTP/executor с пределом; ошибка завершения не скрывается.
HTTP endpoint/auth UI, discovery и производственная частота polling не определены этим классом.
Правила lifecycle сверены с [Java 21 HttpClient](https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpClient.html).

Engine bridge находится в отдельном `addons/device-engine-tessera-adapter`; identity проверяется до датчиков.
Дальше нужны qualification/profile setup, поля динамических входов и отдельная аппаратная квалификация.
Частота опроса не объявляется безопасной по одному API-документу. HELIOS не включён:
доступного официального wire-контракта нет; форму запроса API-документов не отправляли.
