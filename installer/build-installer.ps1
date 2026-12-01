# Production AVM/AVE installers, role selector and portable ZIPs. Does not publish or install.
param(
  [string]$Version = "3.0.1",
  [string]$FfmpegSha256 = "",
  [string]$OutputRoot = "",
  [string]$Compiler = "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe"
)
$ErrorActionPreference = "Stop"
& (Join-Path $PSScriptRoot "build-products.ps1") -Version $Version -FfmpegSha256 $FfmpegSha256 -OutputRoot $OutputRoot -Compiler $Compiler -PortableArchives
