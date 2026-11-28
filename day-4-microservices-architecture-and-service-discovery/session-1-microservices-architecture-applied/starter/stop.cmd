@echo off
rem Stops what run.cmd started. stop.cmd stops the services; stop.cmd --all stops MySQL too (data is kept).
rem In PowerShell type .\stop.cmd.
rem
rem A service is found in two ways, because Windows has two kinds of console window:
rem   1. by the title of its window, sbmc-<name> (the classic console);
rem   2. by its command line, java -jar <name>\target\<name>.jar (Windows Terminal, where the window has no
rem      title of its own). This also stops the same service started by hand from this folder's layout.
setlocal
cd /d "%~dp0"

call :stop order-service
rem TODO(lab-2.5) stop inventory-service here
call :stop pricing-service
call :stop catalog-service

if "%~1"=="--all" docker compose stop
exit /b 0

:stop
echo Stopping %1 ...
taskkill /FI "WINDOWTITLE eq sbmc-%1*" /T /F > nul 2>&1
powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -like '*%1\target\%1.jar*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }" > nul 2>&1
exit /b 0
