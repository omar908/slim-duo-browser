param([Parameter(Mandatory = $true)][string]$MetadataPath)
$ErrorActionPreference = 'Stop'
$repository = Split-Path $PSScriptRoot -Parent
$metadata = Get-Content -Raw -LiteralPath $MetadataPath | ConvertFrom-Json
$output = [System.Text.StringBuilder]::new()
[void]$output.AppendLine('Slim Duo Browser native network filtering — third-party notices')
[void]$output.AppendLine('Engine: Brave adblock-rust 0.13.5, unmodified, MPL-2.0.')
[void]$output.AppendLine('Source: https://github.com/brave/adblock-rust/tree/v0.13.5')
[void]$output.AppendLine('Exact crates.io source archives and checksums: native/filtering/Cargo.lock in the Slim Duo Browser source repository.')
[void]$output.AppendLine('Build glue/source: https://github.com/omar908/slim-duo-browser/tree/main/native/filtering')
[void]$output.AppendLine('The embedded domain resolver uses Public Suffix List data through addr and psl.')
[void]$output.AppendLine('The list is licensed under MPL-2.0. Source: https://publicsuffix.org/list/public_suffix_list.dat')
[void]$output.AppendLine('This list includes build-time and platform-specific dependencies as well as runtime components.')
foreach ($package in ($metadata.packages | Where-Object { $_.name -ne 'vbrowser_filtering' } | Sort-Object name, version)) {
    [void]$output.AppendLine("`n============================================================")
    [void]$output.AppendLine(('{0} {1} — {2}' -f $package.name, $package.version, $package.license))
    [void]$output.AppendLine(('Source: https://crates.io/api/v1/crates/{0}/{1}/download' -f $package.name, $package.version))
    $directory = Split-Path $package.manifest_path -Parent
    $files = @(Get-ChildItem -LiteralPath $directory -File | Where-Object { $_.Name -match '^(LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE|UNLICENSE)' })
    $supplement = Join-Path $repository ('native/filtering/license-supplements/{0}.txt' -f $package.name)
    if (Test-Path -LiteralPath $supplement) { $files += Get-Item -LiteralPath $supplement }
    if ($package.license_file) {
        $explicit = Join-Path $directory $package.license_file
        if (Test-Path -LiteralPath $explicit -PathType Leaf) { $files += Get-Item -LiteralPath $explicit }
    }
    if ($files.Count -eq 0) { throw "No license text found for $($package.name). Inspect its source before shipping." }
    foreach ($file in ($files | Sort-Object FullName -Unique)) {
        $contents = Get-Content -Raw -LiteralPath $file.FullName
        if ($contents -match '(?i)<!DOCTYPE html|<html|I Challenge Thee') { throw "Unexpected HTML instead of license text: $($file.FullName)" }
        [void]$output.AppendLine(('--- {0} ---' -f $file.Name))
        [void]$output.AppendLine($contents)
    }
}
$target = Join-Path $repository 'native/filtering/licenses'
[void][System.IO.Directory]::CreateDirectory($target)
[System.IO.File]::WriteAllText((Join-Path $target 'filtering-notices.txt'), $output.ToString().TrimEnd() + [Environment]::NewLine, [System.Text.UTF8Encoding]::new($false))
