@echo off
rem Stops what run.cmd and second-catalog.cmd started. stop.cmd stops the gateway, the services, the registry
rem and the config server; stop.cmd --all stops the containers too: MySQL, Redis, ActiveMQ and Kafka (MySQL's data is kept). local-config-repo\
rem is left as it is. In PowerShell type .\stop.cmd.
rem
rem A process is found in two ways, because Windows has two kinds of console window:
rem   1. by the title of its window, sbmc-<name> (the classic console);
rem   2. by its command line, java -jar <name>\target\<name>.jar (Windows Terminal, where the window has no
rem      title of its own). This also stops the same service started by hand from this folder's layout.
rem Both ways also catch the second catalogue instance: its title starts with sbmc-catalog-service and it runs
rem the same JAR.
rem
rem taskkill /F ends a process at once: on Windows the services do not say goodbye to the registry. That does
rem not matter here, because the registry is stopped with them. To see a proper shutdown, press Ctrl+C in the
rem window of a service you started by hand.
setlocal
cd /d "%~dp0"

call :stop api-gateway
call :stop order-service
call :stop notification-service
call :stop inventory-service
call :stop pricing-service
call :stop catalog-service
call :stop discovery-server
call :stop config-server

if "%~1"=="--all" docker compose stop
exit /b 0

:stop
echo Stopping %1 ...
taskkill /FI "WINDOWTITLE eq sbmc-%1*" /T /F > nul 2>&1
powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -like '*%1\target\%1.jar*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }" > nul 2>&1
exit /b 0
