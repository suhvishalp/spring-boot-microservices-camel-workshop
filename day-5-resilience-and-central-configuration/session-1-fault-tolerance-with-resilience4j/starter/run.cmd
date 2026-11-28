@echo off
rem Starts ShopCentral on Windows: the infrastructure with Docker Compose, the registry, then every service.
rem
rem   run.cmd            start (builds the JARs first when they are missing)
rem   run.cmd --build    build again, then start. Run stop.cmd first: Windows cannot replace a JAR that is running
rem   stop.cmd           stop the services; the database keeps running (stop.cmd --all stops it too)
rem
rem In PowerShell type .\run.cmd and .\stop.cmd.
rem
rem Every port can be set from outside, before the call:
rem   cmd:          set MYSQL_PORT=13306
rem   PowerShell:   $env:MYSQL_PORT=13306
rem The others are DISCOVERY_PORT, CATALOG_PORT, PRICING_PORT, ORDER_PORT and INVENTORY_PORT.
rem Six JVMs on one laptop: each gets a small heap, JVM_ARGS (default -Xmx256m). set JVM_ARGS=-Xmx192m for less.
rem Each service runs in a minimised window of its own, named sbmc-<name>; its log is in logs\.
setlocal
cd /d "%~dp0"

if "%MYSQL_PORT%"=="" set "MYSQL_PORT=3306"
if "%DISCOVERY_PORT%"=="" set "DISCOVERY_PORT=8761"
if "%CATALOG_PORT%"=="" set "CATALOG_PORT=8081"
if "%PRICING_PORT%"=="" set "PRICING_PORT=8082"
if "%ORDER_PORT%"=="" set "ORDER_PORT=8083"
if "%INVENTORY_PORT%"=="" set "INVENTORY_PORT=8084"
if "%JVM_ARGS%"=="" set "JVM_ARGS=-Xmx256m"

if "%~1"=="--build" goto build
if not exist order-service\target\order-service.jar goto build
goto infrastructure

:build
echo Building, tests skipped. mvnw verify runs them ...
call mvnw.cmd -q -DskipTests package
if errorlevel 1 (
  echo The build failed. If a JAR could not be replaced, a service is still running: stop.cmd first.
  exit /b 1
)

:infrastructure
echo Starting MySQL on port %MYSQL_PORT% ...
docker compose up -d --wait
if errorlevel 1 exit /b 1

if not exist logs mkdir logs

rem The services inherit the port variables set above: each reads its own, and the registry's.
rem The registry first, and nothing else until it answers: the others register when they start.
call :start discovery-server %DISCOVERY_PORT%
call :wait discovery-server %DISCOVERY_PORT%
if errorlevel 1 exit /b 1
call :start catalog-service %CATALOG_PORT%
call :start pricing-service %PRICING_PORT%
call :start inventory-service %INVENTORY_PORT%
call :start order-service %ORDER_PORT%
call :wait catalog-service %CATALOG_PORT%
if errorlevel 1 exit /b 1
call :wait pricing-service %PRICING_PORT%
if errorlevel 1 exit /b 1
call :wait inventory-service %INVENTORY_PORT%
if errorlevel 1 exit /b 1
call :wait order-service %ORDER_PORT%
if errorlevel 1 exit /b 1
echo The registry: http://localhost:%DISCOVERY_PORT%/ . Give the services ten seconds to find each other.
exit /b 0

:start
rem A service that already answers is left alone, as run.sh does.
curl -fs http://localhost:%2/actuator/health > nul 2>&1
if not errorlevel 1 (
  echo %1 is already running on port %2
  exit /b 0
)
echo Starting %1 on port %2 ...
start "sbmc-%1" /min cmd /c "java %JVM_ARGS% -jar %1\target\%1.jar --server.port=%2 %RUN_ARGS% > logs\%1.log 2>&1"
exit /b 0

:wait
set tries=0
:waitloop
curl -fs http://localhost:%2/actuator/health > nul 2>&1
if not errorlevel 1 (
  echo %1 is up: http://localhost:%2/actuator/health
  exit /b 0
)
set /a tries+=1
if %tries% gtr 90 (
  echo %1 did not start. See logs\%1.log
  exit /b 1
)
rem One second. Not "timeout": it refuses to run when the input is not a keyboard.
ping -n 2 127.0.0.1 > nul
goto waitloop
