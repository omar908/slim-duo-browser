# Project-local Windows Rust setup. No global PATH or user toolchain changes.
$ErrorActionPreference = 'Stop'
$repository = Split-Path $PSScriptRoot -Parent
$tools = Join-Path $repository '.tools/rust'
$cargoDirectory = Join-Path $tools 'cargo'
$rustupDirectory = Join-Path $tools 'rustup'
$rustup = Join-Path $cargoDirectory 'bin/rustup.exe'
$versionLine = Get-Content (Join-Path $repository 'native/filtering/rust-toolchain.toml') |
    Where-Object { $_ -match '^channel\s*=\s*"([^"]+)"' } | Select-Object -First 1
if ($versionLine -notmatch '^channel\s*=\s*"([^"]+)"') { throw 'Missing pinned Rust version' }
$toolchain = $Matches[1] + '-x86_64-pc-windows-gnu'
$previousCargo = $env:CARGO_HOME
$previousRustup = $env:RUSTUP_HOME
$previousToolchain = $env:RUSTUP_TOOLCHAIN
try {
    $env:CARGO_HOME = $cargoDirectory
    $env:RUSTUP_HOME = $rustupDirectory
    $env:RUSTUP_TOOLCHAIN = $toolchain
    New-Item -ItemType Directory -Force -Path $tools | Out-Null
    if (!(Test-Path -LiteralPath $rustup)) {
        $installer = Join-Path $tools 'rustup-init.exe'
        $checksum = Join-Path $tools 'rustup-init.exe.sha256'
        $url = 'https://static.rust-lang.org/rustup/dist/x86_64-pc-windows-gnu/rustup-init.exe'
        Invoke-WebRequest -Uri $url -OutFile $installer -UseBasicParsing
        Invoke-WebRequest -Uri ($url + '.sha256') -OutFile $checksum -UseBasicParsing
        $expected = ((Get-Content -Raw -LiteralPath $checksum).Trim() -split '\s+')[0]
        if ((Get-FileHash -LiteralPath $installer -Algorithm SHA256).Hash -ne $expected) {
            throw 'Rust installer checksum mismatch'
        }
        & $installer -y --no-modify-path --default-host x86_64-pc-windows-gnu --default-toolchain none --profile minimal
        if ($LASTEXITCODE -ne 0) { throw 'Rust bootstrap failed' }
    }
    & $rustup toolchain install $toolchain --profile minimal --no-self-update
    if ($LASTEXITCODE -ne 0) { throw 'Pinned Rust toolchain installation failed' }
    & $rustup target add --toolchain $toolchain aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
    if ($LASTEXITCODE -ne 0) { throw 'Android Rust target installation failed' }
    & (Join-Path $cargoDirectory 'bin/cargo.exe') --version
    if ($LASTEXITCODE -ne 0) { throw 'Cargo verification failed' }
    Write-Host "Filtering toolchain ready in $tools. It survives Gradle clean."
    Write-Host 'Sync Gradle in Android Studio, then build normally. Android NDK 29.0.14206865 is also required.'
} finally {
    $env:CARGO_HOME = $previousCargo
    $env:RUSTUP_HOME = $previousRustup
    $env:RUSTUP_TOOLCHAIN = $previousToolchain
}
