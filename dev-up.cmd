@echo off
rem Starts api, batch and frontend dev servers at once. Options: scripts\dev-up.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\dev-up.ps1" %*
exit /b %ERRORLEVEL%
