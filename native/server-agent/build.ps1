param([string]$Output = "$PSScriptRoot\build")
$ErrorActionPreference = 'Stop'
$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
$vsRoot = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (!$vsRoot) { throw 'MSVC x64 tools not found' }
$vcVersion = (Get-Content -LiteralPath "$vsRoot\VC\Auxiliary\Build\Microsoft.VCToolsVersion.default.txt" -Raw).Trim()
$vcRoot = "$vsRoot\VC\Tools\MSVC\$vcVersion"
$sdkRoot = "${env:ProgramFiles(x86)}\Windows Kits\10"
$sdkVersion = (Get-ChildItem -LiteralPath "$sdkRoot\Include" -Directory | Where-Object { Test-Path -LiteralPath "$($_.FullName)\um\Windows.h" } | Sort-Object Name -Descending | Select-Object -First 1).Name
if (!$sdkVersion) { throw 'Windows SDK not found' }
$env:INCLUDE = "$vcRoot\include;$sdkRoot\Include\$sdkVersion\ucrt;$sdkRoot\Include\$sdkVersion\shared;$sdkRoot\Include\$sdkVersion\um;$sdkRoot\Include\$sdkVersion\winrt"
$env:LIB = "$vcRoot\lib\x64;$sdkRoot\Lib\$sdkVersion\ucrt\x64;$sdkRoot\Lib\$sdkVersion\um\x64"
$env:PATH = "$vcRoot\bin\Hostx64\x64;$env:PATH"
$null = New-Item -ItemType Directory -Force -Path $Output
$Output = (Resolve-Path -LiteralPath $Output).Path
Push-Location $Output
try {
    $flags = @('/nologo','/std:c++20','/EHsc','/W4','/WX','/O2','/MT','/utf-8','/D_WIN32_WINNT=0x0A00')
    & "$vcRoot\bin\Hostx64\x64\cl.exe" @flags "$PSScriptRoot\src\main.cpp" "$PSScriptRoot\src\windows_collector.cpp" "$PSScriptRoot\src\tls_server.cpp" '/Fe:ave_tb_server_agent.exe' /link /DYNAMICBASE /NXCOMPAT kernel32.lib user32.lib ole32.lib iphlpapi.lib psapi.lib dxgi.lib wevtapi.lib ws2_32.lib secur32.lib crypt32.lib advapi32.lib
    if ($LASTEXITCODE) { throw 'Native collector build failed' }
    & "$vcRoot\bin\Hostx64\x64\cl.exe" @flags "$PSScriptRoot\tests\metrics_test.cpp" '/Fe:ave_tb_agent_metrics_test.exe' /link /DYNAMICBASE /NXCOMPAT
    if ($LASTEXITCODE) { throw 'Metrics test build failed' }
    & '.\ave_tb_agent_metrics_test.exe'
    if ($LASTEXITCODE) { throw 'Metrics tests failed' }
    Get-Item -LiteralPath '.\ave_tb_server_agent.exe' | Select-Object Name,Length
} finally { Pop-Location }
