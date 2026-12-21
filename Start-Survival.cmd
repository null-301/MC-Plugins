@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -File ".\Select-Server.ps1" survival
if errorlevel 1 (pause & exit /b 1)
call Start.cmd
