@echo off
rem Adds a student or organizer account to data\users.csv
cd /d "%~dp0"
"runtime\bin\java.exe" -cp app\campus-event.jar campus.AccountTool data
pause
