#requires -Version 7.2
param([Parameter(Mandatory=$true)][string]$Directory)
$ErrorActionPreference = 'Stop'
# Caller stops its named agent first. Never enumerate or delete unrelated user certificates/keys.
$root = (Resolve-Path -LiteralPath $Directory).Path
$pin = ([IO.File]::ReadAllText((Join-Path $root 'certificate.sha256'))).Trim()
if ($pin -cnotmatch '^[0-9a-f]{64}$') { throw 'Invalid identity fingerprint' }
$public = [Security.Cryptography.X509Certificates.X509Certificate2]::new((Join-Path $root 'agent.cer'))
try {
    $actual = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($public.RawData)).ToLowerInvariant()
    if ($actual -cne $pin) { throw 'Identity certificate does not match fingerprint' }
} finally { $public.Dispose() }
$store = [Security.Cryptography.X509Certificates.X509Store]::new('AVE_ServerAgent',[Security.Cryptography.X509Certificates.StoreLocation]::CurrentUser)
$removed = 0
try {
    $store.Open([Security.Cryptography.X509Certificates.OpenFlags]::ReadWrite -bor [Security.Cryptography.X509Certificates.OpenFlags]::OpenExistingOnly)
    foreach ($certificate in $store.Certificates) {
        try {
            $candidate = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($certificate.RawData)).ToLowerInvariant()
            if ($candidate -cne $pin) { continue }
            $key = [Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($certificate)
            try {
                if ($key -isnot [Security.Cryptography.RSACng]) { throw 'Expected the provisioned Windows CNG key' }
                $key.Key.Delete()
                $store.Remove($certificate)
                $removed++
            } finally { if ($key) { $key.Dispose() } }
        } finally { $certificate.Dispose() }
    }
} finally { $store.Dispose() }
[pscustomobject]@{Directory=$root;OwnCertificatesRemoved=$removed;FilesPreserved=$true}
