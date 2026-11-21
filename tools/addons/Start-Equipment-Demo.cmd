@echo off
setlocal
cd /d "%~dp0\..\.."
set "DEMO_ROOT=%CD%\testbuild\equipment-demo"
set "API_JAR=%CD%\testbuild\ave-tb-equipment-api-test.jar"
set "ADDON_DIR=%CD%\testbuild\addons"
set "JAVA_EXE=C:\Program Files\Java\jdk-21.0.10\bin\javaw.exe"
if not exist "%JAVA_EXE%" set "JAVA_EXE=javaw.exe"
if not exist "%API_JAR%" goto missing
if not exist "%ADDON_DIR%\company-equipment.jar" goto missing
if not exist "%DEMO_ROOT%" mkdir "%DEMO_ROOT%"
start "AVE_TB equipment demo" "%JAVA_EXE%" "-Dave.data=%DEMO_ROOT%\app-data" "-Dave.app=%DEMO_ROOT%" "-Dave.addons.dir=%ADDON_DIR%" "-Dave.addons.dataDir=%DEMO_ROOT%\addon-data" -jar "%API_JAR%"
echo Open Tools - Company equipment. Previously imported catalogues and test drafts are retained.
echo This demo uses isolated application and addon data.
exit /b 0
:missing
echo Build the API test host and company equipment addon first.
pause
exit /b 1
