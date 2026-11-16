# Windows installer + portable zip build (plan: docs/next-version/INSTALLER.md). Keep this file ASCII-only:
# Windows PowerShell 5.1 reads BOM-less UTF-8 as ANSI.
# Requires: JDK 21 (jpackage) and Inno Setup 6 (ISCC.exe) on PATH, and a built jar (mvn -DskipTests package).
param(
  [string]$Version = "3.0",
  [string]$FfmpegSha256 = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$dist = Join-Path $root "dist"
New-Item -ItemType Directory -Force $dist | Out-Null
$pkgInput = Join-Path $dist "pkg-input"
Remove-Item -Recurse -Force $pkgInput -ErrorAction SilentlyContinue
New-Item -ItemType Directory $pkgInput | Out-Null
Copy-Item (Join-Path $root "app\target\led-scheme.jar") $pkgInput

# 1) app-image with the bundled JRE
$img = Join-Path $dist "AVE_ToolBox"
Remove-Item -Recurse -Force $img -ErrorAction SilentlyContinue
# MaxRAMPercentage=75: masks/canvases up to 30000 px need more than the default 25% of RAM (decision D7)
jpackage --type app-image --input $pkgInput --dest $dist --name AVE_ToolBox --main-jar led-scheme.jar `
  --main-class com.vjstb.ledscheme.App --app-version $Version --vendor "AVE_ToolBox" `
  --java-options "-XX:MaxRAMPercentage=75" --icon (Join-Path $root "packaging\icon-main.ico")
if ($LASTEXITCODE -ne 0) { throw "jpackage failed" }

# 2) portable archive: app-image + portable.flag (data lives in the data folder next to the program)
$portable = Join-Path $dist "AVE_ToolBox_portable"
Remove-Item -Recurse -Force $portable -ErrorAction SilentlyContinue
Copy-Item -Recurse $img $portable
New-Item -ItemType File (Join-Path $portable "portable.flag") | Out-Null
Compress-Archive -Path "$portable\*" -DestinationPath (Join-Path $dist "AVE_ToolBox_${Version}_portable.zip") -Force

# 3) Inno Setup installer
$iscArgs = @("/DAppVersion=$Version", "/DAppImageDir=$img")
if ($FfmpegSha256 -ne "") { $iscArgs += "/DFfmpegSha256=$FfmpegSha256" }
iscc @iscArgs (Join-Path $PSScriptRoot "ave_toolbox.iss")
if ($LASTEXITCODE -ne 0) { throw "iscc failed" }
Write-Host "Done: $dist"
