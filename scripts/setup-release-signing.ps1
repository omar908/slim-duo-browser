# Run locally once; passwords never appear in command arguments or repository files.
param(
    [Parameter(Mandatory=$true)][string]$Keystore,
    [string]$Repository = 'omar908/slim-duo-browser'
)
$ErrorActionPreference = 'Stop'
if ($Repository -notmatch '^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$') { throw 'Invalid repository name' }
$keystorePath = (Resolve-Path -LiteralPath $Keystore).Path
$gh = (Get-Command gh -ErrorAction Stop).Source
$keytool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/keytool.exe' } else { (Get-Command keytool -ErrorAction Stop).Source }
& $gh auth status
if ($LASTEXITCODE -ne 0) { throw 'Sign in with gh auth login first' }
$alias = Read-Host 'Release key alias (as shown in Android Studio)'
if ([string]::IsNullOrWhiteSpace($alias)) { throw 'Key alias is required' }
$storePassword = Read-Host 'Keystore password' -AsSecureString
$keyPassword = Read-Host 'Key password (Enter if identical to keystore password)' -AsSecureString
if ($keyPassword.Length -eq 0) { $keyPassword = $storePassword }
function Convert-Secret([Security.SecureString]$Secure) {
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
}
function Set-RepositorySecret([string]$Name, [string]$Value) {
    $start = New-Object System.Diagnostics.ProcessStartInfo
    $start.FileName = $gh
    $start.Arguments = "secret set $Name --repo $Repository"
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardInput = $true
    $process = [Diagnostics.Process]::Start($start)
    try {
        $process.StandardInput.Write($Value)
        $process.StandardInput.Close()
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "Failed to configure $Name" }
        Write-Host "Configured $Name"
    } finally { $process.Dispose() }
}
$previousPassword = $env:SLIM_RELEASE_STORE_PASSWORD
try {
    $env:SLIM_RELEASE_STORE_PASSWORD = Convert-Secret $storePassword
    & $keytool -list -keystore $keystorePath -alias $alias -storepass:env SLIM_RELEASE_STORE_PASSWORD | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Keystore password or alias was not accepted; no secrets were uploaded' }
    Set-RepositorySecret 'ANDROID_KEYSTORE_BASE64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($keystorePath)))
    Set-RepositorySecret 'ANDROID_KEY_ALIAS' $alias
    Set-RepositorySecret 'ANDROID_KEYSTORE_PASSWORD' $env:SLIM_RELEASE_STORE_PASSWORD
    Set-RepositorySecret 'ANDROID_KEY_PASSWORD' (Convert-Secret $keyPassword)
    Write-Host 'Release signing is configured. Keep an offline backup of the original keystore and passwords.'
} finally {
    $env:SLIM_RELEASE_STORE_PASSWORD = $previousPassword
    $storePassword.Dispose()
    if (![object]::ReferenceEquals($keyPassword,$storePassword)) { $keyPassword.Dispose() }
}
