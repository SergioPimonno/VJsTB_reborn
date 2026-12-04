#requires -Version 7.2
param([Parameter(Mandatory=$true)][string]$Directory)
$ErrorActionPreference = 'Stop'
if (Test-Path -LiteralPath $Directory) { throw 'Choose a new identity directory' }
$null = New-Item -ItemType Directory -Path $Directory
$Directory = (Resolve-Path -LiteralPath $Directory).Path
# Apply a private ACL before writing secrets. A dedicated user store is not a trusted-root store.
$userSid = [Security.Principal.WindowsIdentity]::GetCurrent().User
$acl = [Security.AccessControl.DirectorySecurity]::new()
$acl.SetOwner($userSid)
$acl.SetAccessRuleProtection($true, $false)
foreach ($sid in @($userSid, [Security.Principal.SecurityIdentifier]::new('S-1-5-18'), [Security.Principal.SecurityIdentifier]::new('S-1-5-32-544'))) {
    $rule = [Security.AccessControl.FileSystemAccessRule]::new($sid, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow')
    $acl.AddAccessRule($rule)
}
Set-Acl -LiteralPath $Directory -AclObject $acl
$password = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).ToLowerInvariant()
$token = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).ToLowerInvariant()
$rsa = [Security.Cryptography.RSA]::Create(3072)
$persistent = $null
$store = $null
$storeOpened = $false
$pfx = $null
$completed = $false
try {
    $request = [Security.Cryptography.X509Certificates.CertificateRequest]::new('CN=AVE Server Agent', $rsa, [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)
    $request.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509BasicConstraintsExtension]::new($false,$false,0,$true))
    $request.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509KeyUsageExtension]::new([Security.Cryptography.X509Certificates.X509KeyUsageFlags]::DigitalSignature,$true))
    $usages = [Security.Cryptography.OidCollection]::new()
    $null = $usages.Add([Security.Cryptography.Oid]::new('1.3.6.1.5.5.7.3.1'))
    $request.CertificateExtensions.Add([Security.Cryptography.X509Certificates.X509EnhancedKeyUsageExtension]::new($usages,$true))
    $certificate = $request.CreateSelfSigned([DateTimeOffset]::UtcNow.AddMinutes(-5), [DateTimeOffset]::UtcNow.AddYears(1))
    try {
        [IO.File]::WriteAllBytes((Join-Path $Directory 'agent.cer'), $certificate.Export([Security.Cryptography.X509Certificates.X509ContentType]::Cert))
        [IO.File]::WriteAllText((Join-Path $Directory 'client.token'),$token)
        $pin = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($certificate.RawData)).ToLowerInvariant()
        [IO.File]::WriteAllText((Join-Path $Directory 'certificate.sha256'),$pin)
        @{protocol=1;certificateSha256=$pin;certificateStore='CurrentUser/AVE_ServerAgent';expiresUtc=$certificate.NotAfter.ToUniversalTime().ToString('o')} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Directory 'pairing.json') -Encoding UTF8
        # Write the protected files first. Any later failure rolls back only this new key/certificate.
        $pfx = $certificate.Export([Security.Cryptography.X509Certificates.X509ContentType]::Pfx,$password)
        $persistent = [Security.Cryptography.X509Certificates.X509Certificate2]::new($pfx,$password,
            [Security.Cryptography.X509Certificates.X509KeyStorageFlags]::UserKeySet -bor [Security.Cryptography.X509Certificates.X509KeyStorageFlags]::PersistKeySet)
        $store = [Security.Cryptography.X509Certificates.X509Store]::new('AVE_ServerAgent',[Security.Cryptography.X509Certificates.StoreLocation]::CurrentUser)
        $store.Open([Security.Cryptography.X509Certificates.OpenFlags]::ReadWrite)
        $storeOpened = $true
        $store.Add($persistent)
        $completed = $true
        [pscustomobject]@{Directory=$Directory;CertificateSha256=$pin;CertificateProvisioned=$true;ServiceInstalled=$false}
    } finally { $certificate.Dispose() }
} finally {
    try {
        if (!$completed -and $persistent) {
            $key = [Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($persistent)
            try { if ($key -is [Security.Cryptography.RSACng]) { $key.Key.Delete() } }
            finally { if ($key) { $key.Dispose() }; if ($storeOpened) { $store.Remove($persistent) } }
        }
    } finally {
        if ($store) { $store.Dispose() }
        if ($persistent) { $persistent.Dispose() }
        if ($pfx) { [Array]::Clear($pfx,0,$pfx.Length) }
        $rsa.Dispose(); $password=$null; $token=$null
    }
}
