@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0ensure-memurai.ps1"
exit /b %ERRORLEVEL%
