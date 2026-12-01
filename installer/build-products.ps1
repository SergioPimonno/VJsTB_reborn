# Build two products from one verified JAR. Use a new output directory to preserve existing builds.
param(
  [string]$Version = "3.0.1",
  [string]$OutputRoot = "",
  [string]$Compiler = "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe",
  [string]$FfmpegSha256 = "",
  [switch]$Review,
  [switch]$PortableArchives
)
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
if (!$OutputRoot) { $OutputRoot = Join-Path $root ("dist\products-" + (Get-Date -Format "yyyyMMdd-HHmmss")) }
if (Test-Path $OutputRoot) { throw "OutputRoot must be a new directory: $OutputRoot" }
if (!(Test-Path $Compiler)) { throw "Inno Setup compiler not found: $Compiler" }
$jar = Join-Path $root "app\target\led-scheme.jar"
if (!(Test-Path $jar)) { throw "Build and test the application before packaging." }
$package = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
if (!(Test-Path $package)) { throw "JAVA_HOME must point to JDK 21." }
New-Item -ItemType Directory $OutputRoot | Out-Null
$inputDir = Join-Path $OutputRoot "input"
New-Item -ItemType Directory $inputDir | Out-Null
Copy-Item $jar (Join-Path $inputDir "led-scheme.jar")
$suffix = if ($Review) { "_review" } else { "" }
foreach ($product in @(
  @{ Name="AVM_Toolbox"; Id="avm"; Manager=$true; Icon="icon-avm.ico" },
  @{ Name="AVE_ToolBox"; Id="ave"; Manager=$false; Icon="icon-main.ico" }
)) {
  & $package --type app-image --input $inputDir --dest $OutputRoot --name $product.Name --main-jar led-scheme.jar --main-class com.vjstb.ledscheme.App --app-version $Version --vendor $product.Name --java-options "-XX:MaxRAMPercentage=75" --java-options "-Dave.product=$($product.Id)" --icon (Join-Path $root ("packaging\" + $product.Icon))
  if ($LASTEXITCODE -ne 0) { throw "jpackage failed for $($product.Name)" }
  $image = Join-Path $OutputRoot $product.Name
  $compilerArgs = @("/DAppVersion=$Version", "/DAppImageDir=$image", "/O$OutputRoot", "/F$($product.Name)_${Version}${suffix}_setup")
  if ($Review) { $compilerArgs += "/DReviewInstall=1" }
  if ($product.Manager) { $compilerArgs += "/DManagerInstall=1" }
  if ($FfmpegSha256) { $compilerArgs += "/DFfmpegSha256=$FfmpegSha256" }
  $compilerArgs += Join-Path $PSScriptRoot "ave_toolbox.iss"
  & $Compiler @compilerArgs
  if ($LASTEXITCODE -ne 0) { throw "Inno Setup compilation failed for $($product.Name)" }
  if ($PortableArchives) {
    $portable = Join-Path $OutputRoot "$($product.Name)_portable"
    Copy-Item -Recurse $image $portable
    New-Item -ItemType File (Join-Path $portable "portable.flag") | Out-Null
    Compress-Archive -Path "$portable\*" -DestinationPath (Join-Path $OutputRoot "$($product.Name)_${Version}_portable.zip")
  }
}
& $Compiler "/DAppVersion=$Version" "/DChildSuffix=$suffix" "/DPackagesDir=$OutputRoot" "/O$OutputRoot" "/FAudioVideo_Toolbox_${Version}${suffix}_setup" (Join-Path $PSScriptRoot "toolbox-selector.iss")
if ($LASTEXITCODE -ne 0) { throw "Role selector compilation failed" }
Get-ChildItem -LiteralPath $OutputRoot -Filter "*.exe" | Get-FileHash -Algorithm SHA256 | Format-List | Out-File (Join-Path $OutputRoot "SHA256.txt") -Encoding UTF8
Get-FileHash (Join-Path $inputDir "led-scheme.jar") -Algorithm SHA256 | Format-List | Out-File (Join-Path $OutputRoot "SHA256.txt") -Encoding UTF8 -Append
Write-Output "INSTALLER_READY=$OutputRoot"
