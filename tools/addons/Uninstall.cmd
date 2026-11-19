@echo off
setlocal
set "ADDON_TARGET=%USERPROFILE%\.led-scheme\addons"
if defined AVE_ADDONS_DIR set "ADDON_TARGET=%AVE_ADDONS_DIR%"
if exist "%ADDON_TARGET%\company-equipment.jar.pending" (
  move /y "%ADDON_TARGET%\company-equipment.jar.pending" "%ADDON_TARGET%\company-equipment.jar.pending.disabled" >nul
  if errorlevel 1 goto failed
)
if not exist "%ADDON_TARGET%\company-equipment.jar" (
  echo Company equipment addon is not installed.
  exit /b 0
)
move /y "%ADDON_TARGET%\company-equipment.jar" "%ADDON_TARGET%\company-equipment.jar.disabled" >nul
if errorlevel 1 goto failed
echo Addon disabled. Restart AVE_TB. Snapshots, mappings and drafts were kept.
exit /b 0
:failed
echo Could not disable the addon. Close AVE_TB and try again.
pause
exit /b 1
