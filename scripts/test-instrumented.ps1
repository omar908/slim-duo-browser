param(
    [Parameter(Mandatory = $true)][string]$Serial,
    [switch]$Offline,
    [switch]$TcpLoopback,
    [string]$ClassFilter,
    [switch]$UseExistingFilterCache
)

$ErrorActionPreference = 'Stop'
$previousJavaOptions = $env:JAVA_TOOL_OPTIONS
$socketBlocker = $null
$testExitCode = 1
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $adbCommand = Get-Command adb -ErrorAction SilentlyContinue
    $adbPath = if ($adbCommand) { $adbCommand.Source } else { $null }
    if (-not $adbPath) {
        $sdkCandidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)
        if ($env:LOCALAPPDATA) { $sdkCandidates += Join-Path $env:LOCALAPPDATA 'Android/SDK' }
        foreach ($sdk in $sdkCandidates) {
            if (-not $sdk) { continue }
            foreach ($name in @('adb.exe', 'adb')) {
                $candidate = Join-Path $sdk "platform-tools/$name"
                if (Test-Path -LiteralPath $candidate) { $adbPath = $candidate; break }
            }
            if ($adbPath) { break }
        }
    }
    if (-not $adbPath) { throw 'ADB not found. Set ANDROID_HOME or add platform-tools to PATH.' }
    $state = & $adbPath -s $Serial get-state
    if ($LASTEXITCODE -ne 0 -or $state -ne 'device') { throw "Device $Serial is not connected and authorized." }
    if ($TcpLoopback) {
        $socketBlocker = New-TemporaryFile
        $env:JAVA_TOOL_OPTIONS = (@($previousJavaOptions, ('-Djdk.net.unixdomain.tmpdir="' + $socketBlocker.FullName + '"')) | Where-Object { $_ }) -join ' '
    }
    $buildArguments = @(':app:assembleDebug', ':app:assembleDebugAndroidTest')
    if ($Offline) { $buildArguments += '--offline' }
    & .\gradlew.bat @buildArguments
    if ($LASTEXITCODE -ne 0) { throw 'Instrumented APK build failed.' }
    foreach ($apk in @('app/build/outputs/apk/debug/app-debug.apk', 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')) {
        & $adbPath -s $Serial install -r $apk
        if ($LASTEXITCODE -ne 0) { throw "Failed to install $apk" }
    }
    $reportDirectory = Join-Path $PWD ('app/build/reports/instrumented-local/' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss') + '-UTC')
    New-Item -ItemType Directory -Path $reportDirectory -Force | Out-Null
    $report = Join-Path $reportDirectory 'runner.log'
    $runnerArguments = @('-s', $Serial, 'shell', 'am', 'instrument', '-w', '-r')
    if ($ClassFilter) {
        Write-Host "Running an explicit subset: $ClassFilter"
        $runnerArguments += @('-e', 'class', $ClassFilter)
    } else { Write-Host 'Running the ENTIRE instrumented suite (no class filter).' }
    if ($UseExistingFilterCache) { $runnerArguments += @('-e', 'useExistingFilterCache', 'true') }
    $runnerArguments += 'com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner'
    & $adbPath @runnerArguments 2>&1 | Tee-Object -FilePath $report
    $adbExitCode = $LASTEXITCODE
    $output = Get-Content -LiteralPath $report -Raw
    # am instrument may exit 0 even when JUnit failed or the process crashed.
    if ($adbExitCode -ne 0 -or $output -notmatch '(?m)^OK \(\d+ tests?\)' -or $output -match 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed') {
        throw "Instrumented tests failed or did not complete. See $report"
    }
    $passed = [regex]::Matches($output, '(?m)^INSTRUMENTATION_STATUS_CODE: 0\r?$').Count
    $skipped = [regex]::Matches($output, '(?m)^INSTRUMENTATION_STATUS_CODE: -(3|4)\r?$').Count
    $discovered = [regex]::Match($output, '(?m)^INSTRUMENTATION_STATUS: numtests=(\d+)\r?$')
    if (-not $discovered.Success -or [int]$discovered.Groups[1].Value -eq 0 -or
        ($passed + $skipped) -ne [int]$discovered.Groups[1].Value) {
        throw "Runner did not account for every discovered test. See $report"
    }
    Write-Host "Passed: $passed; skipped: $skipped. Report: $report"
    $testExitCode = 0
} catch {
    Write-Error $_ -ErrorAction Continue
} finally {
    $env:JAVA_TOOL_OPTIONS = $previousJavaOptions
    if ($socketBlocker) { Remove-Item -LiteralPath $socketBlocker.FullName }
    Pop-Location
}
exit $testExitCode
