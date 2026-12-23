@echo off
rem Use this instead of start.bat if the window opens but stays blank
cd /d "%~dp0"
start "" "runtime\bin\javaw.exe" -Dprism.order=sw --module-path app\lib --add-modules javafx.controls,javafx.fxml -cp app\campus-event.jar;app\jsoup.jar;app\gson.jar campus.MainApp
