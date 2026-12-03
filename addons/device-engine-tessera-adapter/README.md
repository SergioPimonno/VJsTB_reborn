# Tessera → Device Engine

Исследовательская библиотека DE-08, версия 0.0.0. Нет ServiceLoader/provider, target UI, discovery,
managed package/установки, SDK производителя или изменения базового host/installer.
Не копировать JAR напрямую в addons пользователя.

Зависимости предоставляются отдельно: Engine SPI, Tessera contract/HTTP library, host Jackson, JDK 21.
Maven `systemPath` нужен только для локального исследования; JUnit test-only, shading/дублирования host нет.

`Configuration` задаёт логический deviceId, точную model/firmware 3.5.2, ожидаемый serial, до шести
явно выбранных полей из документарного профиля и TTL 1..60 s. Ни firmware, ни identity не выводятся из IP.
Список сохраняется неизменяемым; недопустимые модели/версии/датчики/дубликаты отклоняются до connect.
TTL — срок годности кэша, не доказательство допустимой частоты опроса.

`http(endpoint)` создаёт Connector; ресурсы открываются только при явном `connect`.
Вся цепочка чтения: processor-type → software-version → serial-number → выбранные датчики.
Identity каждый раз берётся из ответа. При известном несовпадении текущая сессия блокирует все дальнейшие запросы
до явного повторного подключения; отсутствие/ошибка identity запрещает чтение датчиков, но может восстановиться.
Общий бюджет цикла 1 s, отдельный запрос не более 250 ms и оставшегося бюджета. Параллельные poll запрещены.
Эти пределы ограничивают ресурсы программы, не являются аппаратно подтверждённым режимом polling.

Sample сохраняет наблюдаемые model/firmware и источник fixture/documented. False fan activity, 0 RPM,
unknown и unsupported не смешиваются. Reason codes сохраняют документированную ошибку и неуспешный HTTP status.
На ошибке цикла Engine сохраняет предыдущие данные stale. Ошибки whole-cycle на нынешнем Engine SPI
отображаются как общий `adapter_read_failed`; точный код исключения доступен в транспортном/адаптерном тесте.
Чтобы показывать детальный код whole-cycle в продукте, нужен отдельный reviewed error contract Engine.
Физические порты, receiving-card count, LED backup, health вентилятора не выводятся из имеющихся датчиков.

Engine и Manager читают общий кэш; собственный timer/поллер в адаптере отсутствует.
В тестах используется 60 s Engine interval (либо ускоренные fake-only проверки). Это не пресет для прибора.
Перед hardware provider нужны явный endpoint/identity/частота и отдельная квалификация на модели/прошивке.

## Проверки

Java 21. Сначала `mvn -B -ntp verify` в `addons/device-engine-brompton`, затем здесь.
66 contract/decoder/HTTP tests + 12 bridge tests. Hardware requests: 0.
`tools/addons/TesseraAdapterProbe.java` запускается с собранными JAR и настоящим loopback HTTP server:
Engine → HTTP → decoder → ManagerData, 50 cache reads без GET, serial mismatch latch и отсутствие оставшихся потоков.

Rollback — прежние research bundles сохранить; библиотека не установлена в пользовательский host.
Официальные источники/границы: README соседнего contract-модуля и Obsidian
`device engine/research/TESSERA_CONTRACT_2026-12-03.md`, `TESSERA_BRIDGE_2026-12-03.md`.
HELIOS ожидает официальный API-контракт; vendor form не отправлялась.
