@echo off
rem Stops what run.cmd started. stop.cmd stops the applications; stop.cmd --all stops MySQL too (data is kept).
rem The applications are found by the title of their window, sbmc-<name>; nothing else is touched.
setlocal
cd /d "%~dp0"

call :stop shopcentral

if "%1"=="--all" docker compose stop
endlocal
exit /b 0

:stop
echo Stopping %1 ...
taskkill /FI "WINDOWTITLE eq sbmc-%1*" /T /F > nul 2>&1
exit /b 0
