[CmdletBinding()]
param(
    [switch]$TcpLoopback,
    [switch]$Offline,
    [string[]]$Tasks = @('testDebugUnitTest', 'assembleDebug', 'assembleDebugAndroidTest')
)
$ErrorActionPreference = 'Stop'
$labRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../experiments/geckoview-policy-lab'))
$rootProperties = Join-Path $PSScriptRoot '../local.properties'
$labProperties = Join-Path $labRoot 'local.properties'
if (!(Test-Path -LiteralPath $labProperties) -and (Test-Path -LiteralPath $rootProperties)) {
    Copy-Item -LiteralPath $rootProperties -Destination $labProperties
}
$previousJavaOptions = $env:JAVA_TOOL_OPTIONS
$socketBlocker = $null
try {
    if ($TcpLoopback) {
        $socketBlocker = New-TemporaryFile
        $env:JAVA_TOOL_OPTIONS = (@($previousJavaOptions, ('-Djdk.net.unixdomain.tmpdir="' + $socketBlocker.FullName + '"')) | Where-Object { $_ }) -join ' '
    }
    $labArguments = @('-p', $labRoot) + $Tasks + @('--no-parallel', '--console', 'plain')
    if ($Offline) { $labArguments += '--offline' }
    & (Join-Path $labRoot 'gradlew.bat') @labArguments
    $labExit = $LASTEXITCODE
} finally {
    $env:JAVA_TOOL_OPTIONS = $previousJavaOptions
    if ($socketBlocker) { Remove-Item -LiteralPath $socketBlocker.FullName }
}
exit $labExit
