@echo off
rem A second instance of catalog-service, for the load-balancing and dead-instance labs (D4-S2).
rem
rem   second-catalog.cmd           start it on CATALOG2_PORT (8091); it registers as catalog-service:8091
rem   second-catalog.cmd --kill    kill it at once: no deregistration, as in a crash
rem   stop.cmd                     stops it with everything else
rem
rem In PowerShell type .\second-catalog.cmd.
rem
rem Run run.cmd first. The same MYSQL_PORT, CONFIG_PORT and DISCOVERY_PORT as there, if you moved them: this instance reads
rem them from the window it is started in, not from run.cmd.
setlocal
cd /d "%~dp0"

if "%CATALOG2_PORT%"=="" set "CATALOG2_PORT=8091"
if "%JVM_ARGS%"=="" set "JVM_ARGS=-Xmx256m"

if "%~1"=="--kill" goto kill

if not exist catalog-service\target\catalog-service.jar (
  echo catalog-service\target\catalog-service.jar is missing. Run run.cmd first.
  exit /b 1
)
curl -fs http://localhost:%CATALOG2_PORT%/actuator/health > nul 2>&1
if not errorlevel 1 (
  echo catalog-service-2 is already running on port %CATALOG2_PORT%
  exit /b 0
)
if not exist logs mkdir logs
echo Starting catalog-service-2 on port %CATALOG2_PORT% ...
start "sbmc-catalog-service-2" /min cmd /c "java %JVM_ARGS% -jar catalog-service\target\catalog-service.jar --server.port=%CATALOG2_PORT% %RUN_ARGS% > logs\catalog-service-2.log 2>&1"

set tries=0
:waitloop
curl -fs http://localhost:%CATALOG2_PORT%/actuator/health > nul 2>&1
if not errorlevel 1 (
  echo catalog-service-2 is up: http://localhost:%CATALOG2_PORT%/actuator/health
  exit /b 0
)
set /a tries+=1
if %tries% gtr 90 (
  echo catalog-service-2 did not start. See logs\catalog-service-2.log
  exit /b 1
)
rem One second. Not "timeout": it refuses to run when the input is not a keyboard.
ping -n 2 127.0.0.1 > nul
goto waitloop

:kill
rem Found like stop.cmd finds a service: by the window's title, then by the command line. The command line of
rem this instance differs from the first one's only in the port, so the port is part of the pattern.
taskkill /FI "WINDOWTITLE eq sbmc-catalog-service-2*" /T /F > nul 2>&1
powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -like '*catalog-service.jar*--server.port=%CATALOG2_PORT%*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }" > nul 2>&1
echo catalog-service-2 is dead, killed at %TIME%. The registry does not know yet.
exit /b 0
