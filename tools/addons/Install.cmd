@echo off
setlocal
set "ADDON_TARGET=%USERPROFILE%\.led-scheme\addons"
if defined AVE_ADDONS_DIR set "ADDON_TARGET=%AVE_ADDONS_DIR%"
if not exist "%~dp0company-equipment.jar" goto failed
if not exist "%ADDON_TARGET%" mkdir "%ADDON_TARGET%"
if errorlevel 1 goto failed
if exist "%ADDON_TARGET%\company-equipment.jar" (
  copy /y "%ADDON_TARGET%\company-equipment.jar" "%ADDON_TARGET%\company-equipment.jar.previous" >nul
  if errorlevel 1 goto failed
)
set "INCOMING=%ADDON_TARGET%\company-equipment.%RANDOM%-%RANDOM%.tmp"
copy /b /y "%~dp0company-equipment.jar" "%INCOMING%" >nul
if errorlevel 1 goto failed
move /y "%INCOMING%" "%ADDON_TARGET%\company-equipment.jar.pending" >nul
if errorlevel 1 goto failed
move /y "%ADDON_TARGET%\company-equipment.jar.pending" "%ADDON_TARGET%\company-equipment.jar" >nul 2>nul
if errorlevel 1 (
  if not exist "%ADDON_TARGET%\company-equipment.jar" goto failed
  echo Update staged. Restart AVE_TB. On a legacy host, close the application and run Install.cmd again.
  exit /b 0
)
echo Company equipment addon installed in "%ADDON_TARGET%".
echo Restart an AVE_TB build that supports Addon API 1.
exit /b 0
:failed
echo Installation failed. Close AVE_TB and check the path and access rights.
pause
exit /b 1
