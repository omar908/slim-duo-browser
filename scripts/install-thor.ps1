[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$Serial,
    [string]$ApkPath
)

$ErrorActionPreference = 'Stop'
$repository = Split-Path $PSScriptRoot -Parent
if (!$ApkPath) {
    $ApkPath = Join-Path $repository 'app/release/app-release.apk'
}
if (!(Test-Path -LiteralPath $ApkPath -PathType Leaf)) {
    throw "APK not found at $ApkPath. Generate the signed release in app/release first."
}
$apk = (Resolve-Path -LiteralPath $ApkPath).Path

$adbCommand = Get-Command adb -ErrorAction SilentlyContinue
if ($adbCommand) {
    $adb = $adbCommand.Source
} else {
    $sdk = $env:ANDROID_HOME
    $properties = Join-Path $repository 'local.properties'
    if (Test-Path -LiteralPath $properties) {
        $sdkLine = Get-Content -LiteralPath $properties | Where-Object { $_ -match '^sdk\.dir=' } |
            Select-Object -First 1
        if ($sdkLine) {
            $sdk = $sdkLine.Substring('sdk.dir='.Length).Trim().Replace('\\', '\').Replace('\:', ':')
        }
    }
    if (!$sdk) { $sdk = $env:ANDROID_SDK_ROOT }
    if (!$sdk) { throw 'ADB not found. Set the Android SDK path in local.properties or add adb to PATH.' }
    $adb = Join-Path $sdk 'platform-tools/adb.exe'
    if (!(Test-Path -LiteralPath $adb -PathType Leaf)) { throw "ADB not found at $adb." }
}

if (!$Serial) {
    $devices = & $adb devices -l
    if ($LASTEXITCODE -ne 0) { throw 'ADB could not list connected devices.' }
    $thors = @($devices | ForEach-Object {
        if ($_ -match '^(\S+)\s+device\s+.*\bmodel:AYN_Thor\b') { $Matches[1] }
    })
    if ($thors.Count -ne 1) {
        throw 'Connect one Thor and accept its USB debugging prompt, or choose a device with -Serial.'
    }
    $Serial = $thors[0]
}

$state = & $adb -s $Serial get-state
if ($LASTEXITCODE -ne 0 -or $state -ne 'device') {
    throw "Device $Serial is unavailable. Check its connection and USB debugging authorization."
}

if ($PSCmdlet.ShouldProcess($Serial, "Update the app using $apk while keeping app data")) {
    & $adb -s $Serial install -r $apk
    if ($LASTEXITCODE -ne 0) {
        throw 'APK update failed. The signed release must use the same signing key as the installed app.'
    }
    Write-Host 'Release installed. Existing app data was preserved.'
}
