# Windows PowerShell 5.1+ or PowerShell 7. Keep the DPAPI backup outside the project.
param(
  [Parameter(Mandatory=$true)][string]$Backup,
  [string]$Unsigned,
  [string]$Output,
  [switch]$Create
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
$scope = [Security.Cryptography.DataProtectionScope]::CurrentUser
$backupPath = [IO.Path]::GetFullPath($Backup)
$jdk = Join-Path $env:JAVA_HOME 'bin'
$tools = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0'
$tempStore = Join-Path ([IO.Path]::GetDirectoryName($backupPath)) ("tmp-"+[guid]::NewGuid().ToString('N')+".p12")
try {
  if ($Create) {
    if (Test-Path -LiteralPath $backupPath) { throw 'Refusing to replace an existing identity.' }
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $env:MIANYU_KEY_PASSWORD = [Convert]::ToBase64String($bytes)
    & (Join-Path $jdk 'keytool.exe') -genkeypair -storetype PKCS12 -keystore $tempStore -storepass:env MIANYU_KEY_PASSWORD -alias preview -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=MianYu Preview'
    if ($LASTEXITCODE -ne 0) { throw 'Key generation failed' }
    $data = [byte[]]($bytes + [IO.File]::ReadAllBytes($tempStore))
    $encrypted = [Security.Cryptography.ProtectedData]::Protect($data,$null,$scope)
    $stream = [IO.File]::Open($backupPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write)
    try { $stream.Write($encrypted,0,$encrypted.Length) } finally { $stream.Dispose() }
  }
  $saved = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($backupPath),$null,$scope)
  $env:MIANYU_KEY_PASSWORD = [Convert]::ToBase64String($saved[0..31])
  [IO.File]::WriteAllBytes($tempStore,$saved[32..($saved.Length-1)])
  & (Join-Path $jdk 'keytool.exe') -list -storetype PKCS12 -keystore $tempStore -storepass:env MIANYU_KEY_PASSWORD -alias preview
  if ($LASTEXITCODE -ne 0) { throw 'Invalid backup' }
  if ($Unsigned) {
    if (!$Output -or (Test-Path -LiteralPath $Output)) { throw 'Choose a new output file' }
    $meta = & (Join-Path $tools 'aapt.exe') dump badging $Unsigned
    if ($LASTEXITCODE -ne 0 -or $meta[0] -notmatch "^package: name='cn\.mianyu\.asmr\.preview' ") { throw 'Only the preview package can be signed' }
    & (Join-Path $tools 'apksigner.bat') sign --ks $tempStore --ks-pass env:MIANYU_KEY_PASSWORD --ks-key-alias preview --v4-signing-enabled false --out $Output $Unsigned
    if ($LASTEXITCODE -ne 0) { throw 'Signing failed' }
    & (Join-Path $tools 'apksigner.bat') verify --verbose --print-certs $Output
    if ($LASTEXITCODE -ne 0) { throw 'Verification failed' }
  }
} finally {
  Remove-Item -LiteralPath Env:\MIANYU_KEY_PASSWORD -ErrorAction SilentlyContinue
  if (Test-Path -LiteralPath $tempStore) { Remove-Item -LiteralPath $tempStore -Force }
}
