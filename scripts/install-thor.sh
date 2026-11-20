#!/usr/bin/env bash
# Git Bash on Windows. Share device selection and installation with the PowerShell entry point.
set -euo pipefail

script_directory="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
exec powershell.exe -NoProfile -ExecutionPolicy Bypass \
    -File "$(cygpath -w "$script_directory/install-thor.ps1")" "$@"
