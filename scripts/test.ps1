param(
    [switch]$TcpLoopback,
    [switch]$Offline,
    [string]$TestFilter
)

$ErrorActionPreference = 'Stop'
$previousJavaOptions = $env:JAVA_TOOL_OPTIONS
$socketBlocker = $null
$testExitCode = 1
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if ($TcpLoopback) {
        # Some Windows environments can bind Unix-domain sockets but cannot connect
        # to them. An existing file cannot be a socket directory, so Java's PipeImpl
        # falls back to TCP loopback. Scope this workaround to this test invocation.
        $socketBlocker = New-TemporaryFile
        $fallbackOption = '-Djdk.net.unixdomain.tmpdir="' + $socketBlocker.FullName + '"'
        $env:JAVA_TOOL_OPTIONS = (@($previousJavaOptions, $fallbackOption) | Where-Object { $_ }) -join ' '
    }
    $gradleArguments = @(':app:testDebugUnitTest')
    if ($Offline) { $gradleArguments += '--offline' }
    if ($TestFilter) { $gradleArguments += @('--tests', $TestFilter) }
    & .\gradlew.bat @gradleArguments
    $testExitCode = $LASTEXITCODE
} finally {
    $env:JAVA_TOOL_OPTIONS = $previousJavaOptions
    if ($socketBlocker) { Remove-Item -LiteralPath $socketBlocker.FullName }
    Pop-Location
}
exit $testExitCode
