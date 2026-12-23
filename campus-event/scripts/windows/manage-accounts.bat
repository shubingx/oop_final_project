@echo off
rem Adds an account or resets a password in data\users.csv
cd /d "%~dp0"
"runtime\bin\java.exe" -cp app\campus-event.jar campus.AccountTool data
pause
