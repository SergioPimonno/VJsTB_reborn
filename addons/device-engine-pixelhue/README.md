# Pixelhue Q8: interface/backup data projection

Исследовательская библиотека `pixelhue-contract.jar`, version 0.0.0, Java21,
Jackson provided host. Нет Companion/Node/SDK, sockets, auth/token generation,
discovery, transport, UI, provider или процессов; вне reactor/classpath базы.

## Первичное основание

[Vendor-maintained Companion source](https://github.com/bitfocus/companion-module-pixelhue-switcher/tree/355dc774e686c6de7f3e5e4437230cbc8291c2c1),
commit355dc774e686c6de7f3e5e4437230cbc8291c2c1 от01.11.2026,
package version2.2.9, MIT. Manifest указывает Pixelhue maintainer и Q8/P10/P20/P80.
Это версия клиентского модуля, не firmware и не аппаратная приёмка AVE.

Q8 config, ApiClient/HttpClient, Interface/SourceBackup types и feedbacks дают
конкретные GET paths и поля. Код AVE написан отдельно по этим контрактным фактам;
контрольные суммы blobs перечислены в tracked PIXELHUE_CONTRACT_RECEIPT.json.
Внешняя таблица Companion Configuration Guide4.3.4 указывает module2.7.x,
firmware/PixelFlow2.1.0; каталог02.12.2026 содержит Q8/PixelFlow3.0.0. Эти версии
**не сведены к единому подтверждённому сочетанию**. Требуются версия прибора и
соответствующая схема, прежде чем регистрировать аппаратный provider.

## Узкая граница библиотеки

Разрешены только exact bodyless GET:

- `/unico/v1/interface/list-detail`
- `/unico/v1/system/ctrl/source-backup`

PUT на второй path меняет резервирование в Companion, поэтому path без проверки
метода недостаточен. Query/fragment/alternative path/body отвергаются.

`interfacesData`/`backupsData` получают **только data object полного снимка**.
Они не принимают целый HTTP response и не проверяют его успех/идентичность:
source Response type задаёт code/message/data, но просмотренный REST client
не проверяет значение code. Success code здесь не выдуман как0 или200.
Будущий upstream обязан квалифицировать envelope/auth/status/device binding
и лишь затем передавать data. HTTP200 сам по себе не разрешает публикацию.

Interfaces: список<=512, unique nonnegative interfaceId, name, raw state,
raw interfaceType/connectorType/workMode/isLink. IDs/code сохраняются точно,
без вычисления номера физического разъёма из имени или ID. Number local bound
0..2^53-1 согласован с точностью JS-потребителя, не объявлен пределом firmware.
Missing/null/type-invalid/negative дают unknown с причиной, не0. Unknown future
state сохраняется как raw code. linkInfo.isLink не подменяет signal state.

State categories по enum исходного клиента: signal1/2/7, noSignal0/3/8,
disabled4, overload5/6/12, unstable9/10/11, остальные unknown. Copy/backup role
из этих кодов не выводится; название и комментарий source code6 расходятся.
totalCount сохраняется отдельно; countMatches не означает число кабинетов,
физических портов или целостность сети. Если total больше списка, недостающие
строки не создаются. Если total меньше списка, снимок отвергается.

SourceBackup: global enable/primaryFirst отдельно; каждая пара содержит
primarySourceId/Type, backupSourceId/Type, usingSourceId/Type. Выбор сравнивает
**оба поля**, без fallback «не primary → backup». Результаты primary, backup,
other, ambiguous (оба совпадают), unknown (неполные/невалидные пары). Enable0
не стирает raw using-пару; selection не считается событием автоматического
переключения или доказательством исправности резерва. Для события нужны сравнение
полных связанных снимков, source generation/time и аппаратная квалификация.

Partial WS update без списка нельзя считать полным снимком. Будущий cache owner
должен применять delta по подтверждённым ключам и правилам удаления/обновления,
не смешивая поколения и устройства. Наличие «похожего JSON» не разрешает merge.

## Transport и безопасность источника

Source discovers device list через HTTPS19998, берёт API port из объявленного
http protocol, затем open-detail и Authorization. Также WebSocket binary TLV
на WSS19998 `/unico/v1/ucenter/ws?client-type=8`. В source есть обход TLS checking
и debug token logging; они **не перенесены**. Нет поиска первого устройства,
fallback неизвестной модели в PF, копирования чужого auth flow или записи secrets.

Ucenter broadcasts включают несколько устройств; до публикации обязателен
подтверждённый SN binding. Отсутствующий/чужой/conflicting SN нельзя принимать.
Source TLV parser пропускает32byte prefix и имеет неоднозначно названный errCode
как high length bits. Полный binary frame parser здесь не реализован без схемы
prefix/length/captures. Нельзя считать любой Binary WS message проверенным report.

## Проверки

16 fixture tests и packaged PixelhueDataProbe: signal categories, unknown,
count/ID bounds, source ID+type correlation, same-primary-backup ambiguity,
enable/selection separation, REST envelope rejection, strict UTF-8/JSON limits.
0 failures/errors/skips; сеть/оборудование0. Payload<=256KiB, depth12,
parser string4096/name1024, number length64, immutable lists.

Размеры/SHA: `docs/device engine/PIXELHUE_CONTRACT_RECEIPT.json`.
Канонический отчёт: Obsidian `device engine/research/PIXELHUE_CONTRACT_2026-12-03.md`.
Статусы только DE-10 в трекере. Ещё нужны firmware/API compatibility, success
envelope, identity/auth/TLS, full WS framing/deltas, physical card/port mapping,
bounded lifecycle и реальная read-only/нагрузочная квалификация Q8.
