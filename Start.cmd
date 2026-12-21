@echo off
cd /d "%~dp0server" || exit /b 1
java -Xms1G -Xmx4G -Dfile.encoding=UTF-8 -jar paper.jar --nogui
pause
