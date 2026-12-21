@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -File ".\Setup.ps1" -Interactive
pause
