# SNMP GET transport — локальный протокольный срез

Standalone Java 21 library, не зарегистрированный аппаратный adapter и не часть base reactor/installer.
SNMP4J **3.13.2** (`org.snmp4j:snmp4j`) — единственная runtime-зависимость. Подтверждена
[производителем](https://agentpp.com/download.html) и Maven Central 02.12.2026.
Это open-source SNMP4J; коммерческие SMI-PRO/AgentX и нативные SDK не используются.

`SnmpGetClient` получает уже разрешённый адрес/порт, community bytes, timeout и точный allowlist OID.
Создание объекта не открывает сокет. Первый явный `get()` запускает транспорт; `close()` отменяет
ожидание и закрывает сессию. Разрешены только GET, 1..32 OID, один запрос одновременно,
timeout 50..5000 мс, без автоматического retry. Discovery/GETNEXT/BULK/SET/traps отсутствуют.
Community не имеет значения по умолчанию и не выводится в diagnostics. Это SNMPv2c, без шифрования;
для конкретного устройства версию/доступ определяет отдельный version gate, которого в этом срезе нет.

Ответы сохраняют ASN.1 syntax и текст без потери unsigned Counter64. Missing/exception/неизвестный тип
не становятся нулём. Пакетные ошибки, неожиданные OID, peer и размер набора отклоняются.
Буфер входящего UDP ограничен 16 KiB, строковое поле — 4096 bytes; выдача неизменяема.
TTL/stale/backoff и идентичность устройства относятся к Engine/адаптеру, а не к транспорту.
API только чтения — граница нашего клиента; библиотека SNMP4J сама по себе не является sandbox.

11 тестов выполняются только на UDP loopback с синтетическим SNMP responder:
GET/v2c, Counter64 и ноль, noSuchInstance, wrong/duplicate OID, PDU error/short response,
timeout без retry и восстановление, interruption, concurrent rejection, close и повторный bind порта,
неизвестный тип/слишком длинная строка, конфигурация и отсутствие запуска до запроса.
Это не аппаратная квалификация COEX или доказательство правильности любого MIB.

```text
mvn -B -ntp -DargLine=-Djava.awt.headless=true verify
```

При сборке локального комплекта: `target/snmp-readonly.jar`, неизменённый
`snmp4j-3.13.2.jar` в отдельном `lib/`, этот README и содержимое `licenses/`.
Собственный JAR не shaded. В базовый classpath AVE_TB их не добавлять.
Для установки через managed packages ещё нужны descriptor, host/Engine compatibility и provider.
Размер измерять по полному комплекту, включая зависимость. Версия 0.0.0 — local coordinate, не релиз AVE_ToolBox.
