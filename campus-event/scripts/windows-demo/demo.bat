@echo off
rem Self-running demo. Uses demo-data only; the data folder is not touched.
rem Do not move the mouse while it runs (about 2 minutes).
cd /d "%~dp0"
"runtime\bin\java.exe" --module-path app\lib --add-modules javafx.controls,javafx.fxml -cp app\campus-event.jar;app\jsoup.jar;app\gson.jar;app\demo.jar campus.demo.DemoApp demo-data demo-shots > demo.log 2>&1
type demo-shots\result.txt
if not "%~1"=="nopause" pause
