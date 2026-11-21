@echo off
setlocal
chcp 65001 >nul
set PYTHONUTF8=1
cd /d "%~dp0\..\.."
python tools\1c-prototype\build.py
if errorlevel 1 goto failed
python tools\1c-prototype\selftest.py
if errorlevel 1 goto failed
python tools\1c-prototype\gateway.py
if errorlevel 1 goto failed
exit /b 0
:failed
echo.
echo Prototype stopped. Read the error and logs above.
pause
exit /b 1
