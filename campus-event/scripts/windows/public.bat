@echo off
rem Campus Event Manager server with a temporary public address (Cloudflare Tunnel)
rem Keep this window open while others are using it
cd /d "%~dp0"
title Campus Event Public Server
where cloudflared >nul 2>nul && goto run
if exist "%ProgramFiles(x86)%\cloudflared\cloudflared.exe" goto run
if exist "%ProgramFiles%\cloudflared\cloudflared.exe" goto run
echo This needs cloudflared, a free tool made by Cloudflare. It is not installed yet.
choice /c YN /m "Install it now with winget"
if errorlevel 2 goto end
winget install --id Cloudflare.cloudflared -e
:run
"runtime\bin\java.exe" -cp app\campus-event.jar;app\gson.jar campus.server.ServerMain data --tunnel %*
:end
pause
