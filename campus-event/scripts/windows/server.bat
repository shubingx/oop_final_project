@echo off
rem Campus Event Manager server - keep this window open while others are using it
cd /d "%~dp0"
title Campus Event Server
"runtime\bin\java.exe" -cp app\campus-event.jar;app\gson.jar campus.server.ServerMain data %*
pause
