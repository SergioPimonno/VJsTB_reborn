# Barco Event Master: fixed read contract

Исследовательская библиотека `barco-contract.jar`, version 0.0.0, Java 21,
Jackson из provided host. Нет Toolset/SDK/native, transport/provider/UI/processes.
Не входит в reactor/classpath базы; не делает сетевых запросов.

## Источник и границы совместимости

[R5919184 /02](https://www.barco.com/manuals/R5919184/index), дата 27.01.2026,
проверен 03.12.2026. Прочитаны отдельные главы
[Toolset 9.x](https://www.barco.com/manuals/R5919184/qdfkzg2ca1aj.html) и
[10.x](https://www.barco.com/manuals/R5919184/j0kwaa6n0sm5.html).
Заявленная Availability all относится к конкретной главе; не означает поддержку
любого Barco или любой прошивки. Для реального adapter нужны observed frame model,
firmware, совместимость Toolset и version-specific capabilities.

В обе главы помещён одинаковый пример getFrameSettings с Encore3/Version10.0.0.
Пример 9.x не доказывает работу этого сочетания на Toolset9. Toolset enum этой
библиотеки фиксирует выбранный источник, не выполняет runtime qualification.
Список FrameType включает E2/S3/Ex/IP-4K/E2-Gen2/PDS-4K/Encore3; переносить его
на другие продукты ImagePRO/Barco или поддерживать их одним общим флагом нельзя.

[Introduction](https://www.barco.com/manuals/R5919184/gdqy1v2f17as.html)
задаёт fixed port 9999 и отправку master/host при системе из нескольких frames.
HTTP/raw framing/auth/access policy библиотека не угадывает и сокеты не открывает.
Software производителя в пакет не включается.

## Чтение и данные

Пять case-sensitive методов: getFrameSettings, powerStatus, listInputs,
listOutputs, listSourceMainBackup. Нет generic method/params, set/reset/activate,
Take/Save/PowerDown. Запрос имеет jsonrpc 2.0, **строковый** положительный decimal
ID, params object. Для input/output config передаётся inputId/outputCfgId,
для backups inputType. Null selection означает документированное -1/all;
явные config IDs неотрицательные, backup ID 0..99. Другие reads не принимают ID.

Ответ: exact string request ID; numeric ID не приводится к строке. JSON-RPC
result/error взаимоисключающие. В result обязательный integral success:
**0 — успех**, ненулевой — vendor failure. Boolean false, string "0", fractional
0.0 и отсутствие поля не означают успех. RPC failure и vendor failure раздельны,
не становятся healthy/нулевыми показателями. Response presence обязательна;
null/false/0 внутри raw response не подменяются и не считаются telemetry.

Returned raw trees immutable, с Long/BigDecimal/null. Payload <=256 KiB,
depth24, string4096/key256, number length/precision64 и |scale|<=1024,
<=1024 элементов контейнера, <=8192 узлов. Strict UTF-8/duplicate/trailing JSON,
control characters и unpaired surrogates отвергаются.

`ioConfigurations` работает только с INPUTS/OUTPUTS: array <=512, unique
nonnegative integer configuration IDs в локальном int диапазоне, immutable
выбор известных текстовых полей. Это **настроенные конфигурации**, не физические
разъёмы: id8/имя DPInput1 не превращается в «порт9» или стабильный UID.
SyncStatus/VideoStatus/Format/Color_Space/Colorimetry/GammaFx/ColorDepth/Capacity
для inputs сохраняются как полученные строки. Output Format и ColorSampleBit
также raw; по ним не выводятся lock, присутствие сигнала, HDCP или actual FPS.
Missing/null/type-invalid unknown, explicit empty string отдельно observed.
HDRMetaFileIndex остаётся доступен в raw tree, но не считается HDR signal evidence.

Backups response сохраняет конфигурацию возможных источников. Нет предположения
backupActive по наличию Backup, порядку массива или VideoStatus. Для реальной
индикации переключения нужен отдельный квалифицированный источник.

PowerState helper переводит уже извлечённый integer: 0 not present, 1 no AC,
2 no DC, 3 OK; неизвестный/null → UNKNOWN. PowerStatus в manual показан pseudo-JSON,
поэтому per-frame/slot parser не выдуман. Presence ≠ health; physical PSU topology
требует фактической схемы ответа конкретного firmware.

## Проверки и следующий этап

18 адресных тестов и `tools/addons/BarcoReadProbe.java` из packaged JAR:
allowlist, string ID/correlation, vendor/RPC errors, raw/unknown, configuration
IDs и power codes. 0 failures/errors/skips; hardware/network requests 0.

До provider нужны observed identity/version/capability gates, frame/card/connector
mapping, реальные power/backup response shapes, master binding, transport framing,
bounded scheduler/deadlines/cancellation/stale и нагрузочные/стендовые проверки.
Не включать API, discovery или background poll автоматически.
Размеры/SHA: `docs/device engine/BARCO_CONTRACT_RECEIPT.json`; канонический отчёт
Obsidian `device engine/research/BARCO_CONTRACT_2026-12-03.md`. Статусы только DE-10
в трекере. Далее Pixelhue в рамках того же номера.
