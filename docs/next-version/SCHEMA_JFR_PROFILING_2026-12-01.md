# Как измерить торможение общей схемы через JFR

JFR (Java Flight Recorder) записывает выборки выполняемых методов работающей Java-программы. Запись можно включить на уже открытом тестовом AVE_ToolBox, не закрывая проект. Команды ниже вводятся в **PowerShell под той же учётной записью Windows**, из которой запущена программа. Для установленной копии сначала измените имя процесса и обязательно проверьте его командную строку.

1. Откройте тестовую сборку и проблемную схему. В PowerShell найдите рабочий процесс (второй процесс с тем же именем обычно является оболочкой установщика):

   ```powershell
   $jcmd = 'C:\Program Files\Java\jdk-21.0.10\bin\jcmd.exe'
   $jfr = 'C:\Program Files\Java\jdk-21.0.10\bin\jfr.exe'
   $target = Get-Process -Name 'AVE_ToolBox_schema_perf_test' | Sort-Object CPU -Descending | Select-Object -First 1
   $target.Id
   & $jcmd $target.Id VM.command_line
   ```

   Убедитесь, что `java_class_path` указывает на `testbuild\AVE_ToolBox_schema_perf_test\app\led-scheme.jar`. Если процесс не найден, проверьте его имя через `Get-Process *AVE_ToolBox*` и подставьте имя своего тестового EXE.

2. Начните запись на 60 секунд и сразу выполните действия, при которых схема тормозит:

   ```powershell
   $recording = Join-Path $env:USERPROFILE 'Desktop\AVE_schema_profile.jfr'
   & $jcmd $target.Id JFR.start name=SchemaProfile settings=profile duration=60s "filename=$recording"
   ```

   Запись идёт в фоне; окно PowerShell не нужно держать активным. Если закончили раньше, выполните `& $jcmd $target.Id JFR.stop name=SchemaProfile`. После автоматического завершения эта команда сообщит, что запись уже не запущена — это нормально.

3. Проверьте файл и получите список методов:

   ```powershell
   Get-Item $recording | Select-Object FullName,Length
   & $jfr summary $recording
   & $jfr view --width 180 hot-methods $recording
   & $jfr view --width 160 gc-pauses $recording
   ```

   `hot-methods` показывает процент **выборок времени CPU**, а не процент от всех 60 секунд и не точное число вызовов. Метод может оказаться наверху потому, что его вызывают очень часто. Чтобы увидеть цепочку вызовов, используйте `& $jfr print --events jdk.ExecutionSample --stack-depth 64 $recording` (вывод длинный). Для разового снимка работающего потока интерфейса: `& $jcmd $target.Id Thread.print -l | Select-String '"AWT-EventQueue' -Context 0,40 | Select-Object -First 1`. Один снимок может попасть в паузу, поэтому JFR надёжнее.

В профиле от 01.12.2026 было 1490 выборок потока интерфейса за 75 секунд. 1284 из них (86,2%) попали в `ChainLinks.Scope.index` по пути `AppModel.powerChainsTouchingScreen` → `SchemaLoadCalc.screenEdgeShareWatts` → `SchemaCanvasPanel.paintCurrent`. Паузы GC составили 30,4 мс. Это пример интерпретации **того конкретного проекта и сеанса**, а не универсальная норма для других схем.
