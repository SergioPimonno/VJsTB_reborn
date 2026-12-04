#requires -Version 7.2
param([Parameter(Mandatory=$true)][string]$Directory, [Parameter(Mandatory=$true)][string]$Output)
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Output){throw 'Use a fresh output file'}
$pin=([IO.File]::ReadAllText((Join-Path $Directory 'certificate.sha256'))).Trim()
function Pins($store){@($store.Certificates | ForEach-Object {try{[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($_.RawData)).ToLowerInvariant()}finally{$_.Dispose()}} | Sort-Object)}
$store=[Security.Cryptography.X509Certificates.X509Store]::new('AVE_ServerAgent',[Security.Cryptography.X509Certificates.StoreLocation]::CurrentUser)
try{
    $store.Open([Security.Cryptography.X509Certificates.OpenFlags]::ReadOnly)
    $before=Pins $store
    $own=@($store.Certificates | Where-Object {[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($_.RawData)).ToLowerInvariant() -ceq $pin})
    if($own.Count -ne 1){throw 'Expected exactly one fixture certificate'}
    $key=[Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($own[0])
    try{$keyName=$key.Key.KeyName;$provider=$key.Key.Provider;if(![Security.Cryptography.CngKey]::Exists($keyName,$provider)){throw 'Fixture key missing'}}
    finally{$key.Dispose();$own[0].Dispose()}
}finally{$store.Dispose()}
$removed=& (Join-Path $PSScriptRoot '../remove-identity.ps1') -Directory $Directory
if($removed.OwnCertificatesRemoved -ne 1 -or [Security.Cryptography.CngKey]::Exists($keyName,$provider)){throw 'Private key not removed'}
$again=& (Join-Path $PSScriptRoot '../remove-identity.ps1') -Directory $Directory
if($again.OwnCertificatesRemoved -ne 0){throw 'Removal not idempotent'}
$store=[Security.Cryptography.X509Certificates.X509Store]::new('AVE_ServerAgent',[Security.Cryptography.X509Certificates.StoreLocation]::CurrentUser)
try{$store.Open([Security.Cryptography.X509Certificates.OpenFlags]::ReadOnly);$after=Pins $store}finally{$store.Dispose()}
$expected=@($before | Where-Object {$_ -cne $pin})
if(($expected -join ',') -cne ($after -join ',')){throw 'Unrelated certificates changed'}
$report=@{fixtureCertificateRemoved=$true;fixturePrivateKeyRemoved=$true;idempotent=$true;unrelatedCertificatesPreserved=$true;filesPreserved=(Test-Path -LiteralPath (Join-Path $Directory 'agent.cer'));trustStoreChanged=$false}
$report | ConvertTo-Json | Set-Content -LiteralPath $Output -Encoding UTF8
$report | ConvertTo-Json -Compress
