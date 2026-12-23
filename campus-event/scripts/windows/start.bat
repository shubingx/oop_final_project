@echo off
rem Campus Event Manager - double-click to start
cd /d "%~dp0"
start "" "runtime\bin\javaw.exe" --module-path app\lib --add-modules javafx.controls,javafx.fxml -cp app\campus-event.jar;app\jsoup.jar;app\gson.jar campus.MainApp
