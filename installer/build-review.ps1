# Review installs use distinct AppIds and portable data in a new directory.
param(
  [string]$OutputRoot = "",
  [string]$Compiler = "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe"
)
$ErrorActionPreference = "Stop"
& (Join-Path $PSScriptRoot "build-products.ps1") -Review -OutputRoot $OutputRoot -Compiler $Compiler
