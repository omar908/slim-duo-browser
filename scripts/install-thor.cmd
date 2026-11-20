@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0install-thor.ps1" %*
exit /b %errorlevel%
