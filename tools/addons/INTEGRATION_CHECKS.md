# Device Engine: локальная интеграционная проверка

Канонические исследования, решения и измерения — в Obsidian `device engine`,
указатель `docs/device engine/README.md`. Состояния задач — только в трекере.
Не запускать здесь аппаратные probes MCTRL/Resolume или production установку.

1. Сохранить конкретный host JAR/SHA и список `*.asset.json` выбранного набора.
   Пакеты0.0.0 неизменяемы: новые байты проверять в новом каталоге.
2. Полный reactor `mvn -B -ntp -DargLine=-Djava.awt.headless=true test`
   в изолированном checkout клиента. Оконные skips учитывать отдельно.
3. `run_device_regression.py --output <новый каталог> --maven <mvn.cmd>
   --java-home <JDK21> --workers 2`: полные suites всех `device-engine*` модулей,
   индивидуальные логи/exit codes и сверка XML с текущим итогом Surefire.
4. `prepare_incompatible_fixtures.py --assets <JSON списка asset-путей>
   --output <новый каталог>` создаёт отдельные тестовые архивы с верными hash,
   но отсутствующей host capability. Оригинальные пакеты не меняет.
5. Скомпилировать `MonitorUiProbe.java` и `DevicePackageMatrixProbe.java`
   против выбранного host в отдельный каталог. Запускать Java с
   `-Djava.awt.headless=true`, `-Dave.matrix.incompatible=<fixtures>` и classpath
   **только host + probe classes**, без опциональных JAR на общем classpath.
   Аргументы matrix probe: новый output-каталог, затем каждый реальный asset JSON.
6. Проверить absent, совместную пассивную установку, один явный fixture collector,
   disabled/cascade, remove/cascade, rollback, отказ несовместимого или повреждённого
   пакета до загрузки, сохранность пользовательских данных, выгрузку всех JAR.

`PackageInstaller <каталог> remove <id> [cascade]` удаляет выбранный модуль из
установленного набора. Применяется после перезапуска host, как install/disable.
При обязательных потребителях требуется cascade; учитываются и выключенные
потребители. Данные не удаляются, payload остаётся неактивным кэшем rollback.
Удаление архивного кэша не является частью этой команды. `rollback` возвращает
предыдущее поколение целиком; не изменяет версии и не запускает сборщики.

Для fresh base installer используется существующий `installer/ave_toolbox.iss`
с `TestInstallDir` и отдельным app-image, текущим host JAR и зафиксированным JRE.
Не запускать итоговый EXE автоматически. Считать installerBytes, appImageBytes,
hostJarBytes и SHA отдельно; размеры JAR не выдавать за размер установщика.
Для каждого пакета проверять архивный hash, ZIP bytes и inventory payload bytes.
Shared библиотеки внутри частного пакета учитывать один раз; native Agent отдельно.

API/контрактные JAR без managed manifest — исследовательские артефакты, не готовые
устанавливаемые драйверы. Отдельно проверяются vendor SDK, лицензии, физические
выходы/счётчики/резервирование, нагруженный media-server и длительная запись шоу.
Эти результаты не выводятся из успешной программной матрицы.
