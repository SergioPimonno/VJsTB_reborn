# COEX: автономный декодер

Локальный протокольный срез DE-07, **не устанавливаемый аппаратный адаптер**.
Не включён в базовый Maven reactor, установщик, Engine package или ServiceLoader.
Нет сокетов, SNMP-библиотеки, native runtime, UI или фоновых потоков.

Источник семантики: [NovaStar SNMP Protocol Instructions V1.5.0](https://oss.novastar.tech/uploads/2025/09/SNMP-Protocol-Instructions-V1.5.0.pdf), печатные страницы 13–14; сверено 02.12.2026.
Полная матрица/лицензии/границы моделей — в канонической Obsidian-папке `device engine/research/PROTOCOL_RESEARCH_2026-12-02.md`.

`CoexDecoder.decode(slot, values)` принимает явно выбранный output slot и карту точных OID → decimal text.
Это наш внутренний входной формат, а не JSON-протокол прибора. Транспорт должен сохранять Counter64 без floating point.
Результат — immutable scalar readings с quality/reason/sourceOid. Он не содержит device identity, timestamp, TTL или stale cache; это ответственность будущего адаптера/Engine.
`UNKNOWN` всегда имеет null value. Непонятный enum и неправильное число не становятся исправным портом.
Лимит этого среза — 64 порта на карту; это предел представления Counter64, не объявленный максимум оборудования.
Смысл backup-link enum не установлен: исходное число доступно отдельно, backupLink/backupReady остаются unknown.

Все CSV-примеры в тестах **synthetic**, составлены вручную, не являются ответами устройства.
Они проверяют инверсию битов, порядок, значения выше 2^53/2^63, переполнение, неизвестные поля/enum и неизменяемость.
Аппаратная совместимость, SNMP ASN.1/type, auth, instance suffixes, firmware negotiation, polling и reconnect не проверены.
Декодер сам не выбирает семейство контроллера; будущий адаптер обязан проверить модель/firmware до его применения.

Запуск: Java 21, Maven из окружения проекта, из этой папки:

```text
mvn -B -ntp -DargLine=-Djava.awt.headless=true verify
```

Результат `target/coex-decoder.jar` — исследовательская библиотека; не копировать в пользовательский addons.
Runtime-зависимости — только JDK; JUnit test-only. Версия 0.0.0 — локальный coordinate, не релиз AVE_ToolBox.
