@echo off
rem Starts ShopCentral on Windows: the infrastructure with Docker Compose (MySQL, Redis, and from D7-S2 ActiveMQ
rem and Kafka), the config server, the registry, the five services, and the gateway: eight JVMs. The order matters: a service asks the config server for its configuration before
rem anything else, and registers with the registry when it starts.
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
rem The others are CONFIG_PORT, DISCOVERY_PORT, CATALOG_PORT, PRICING_PORT, ORDER_PORT, INVENTORY_PORT,
rem NOTIFICATION_PORT, GATEWAY_PORT, REDIS_PORT, ACTIVEMQ_PORT, ACTIVEMQ_CONSOLE_PORT and KAFKA_PORT.
rem
rem A light start, for a laptop with 8 GB or a session that needs only part of the system: START names the
rem processes to start (the config server is always needed; the registry by everything that calls by name).
rem   set START=config-server discovery-server pricing-service
rem   set START=config-server discovery-server catalog-service          (D7-S1, D8-S1: the supplier feed;
rem                                                                      with set INFRA=mysql)
rem   set START=config-server discovery-server catalog-service inventory-service pricing-service notification-service order-service
rem                                                                     (D7-S2, D8-S2: order events and the checkout
rem                                                                      preview; set INFRA=mysql activemq)
rem INFRA names the containers to start (default: mysql redis activemq kafka). Kafka is only needed while the
rem order events travel over it:
rem   set ORDER_EVENTS=kafka     order-service sends to the Kafka topic and notification-service reads it
rem                              (default: activemq). Run stop.cmd first; set ORDER_EVENTS= to go back.
rem
rem The stand-alone Camel application of D8-S2 is not started here: feed-agent.cmd, in a window of its own.
rem
rem Eight JVMs on one laptop: each gets a small heap, JVM_ARGS (default -Xmx256m). set JVM_ARGS=-Xmx192m for less.
rem Each process runs in a minimised window of its own, named sbmc-<name>; its log is in logs\.
setlocal
cd /d "%~dp0"

if "%MYSQL_PORT%"=="" set "MYSQL_PORT=3306"
if "%CONFIG_PORT%"=="" set "CONFIG_PORT=8888"
if "%DISCOVERY_PORT%"=="" set "DISCOVERY_PORT=8761"
if "%CATALOG_PORT%"=="" set "CATALOG_PORT=8081"
if "%PRICING_PORT%"=="" set "PRICING_PORT=8082"
if "%ORDER_PORT%"=="" set "ORDER_PORT=8083"
if "%INVENTORY_PORT%"=="" set "INVENTORY_PORT=8084"
if "%NOTIFICATION_PORT%"=="" set "NOTIFICATION_PORT=8087"
if "%REDIS_PORT%"=="" set "REDIS_PORT=6379"
if "%GATEWAY_PORT%"=="" set "GATEWAY_PORT=8080"
if "%ACTIVEMQ_PORT%"=="" set "ACTIVEMQ_PORT=61616"
if "%ACTIVEMQ_CONSOLE_PORT%"=="" set "ACTIVEMQ_CONSOLE_PORT=8161"
if "%KAFKA_PORT%"=="" set "KAFKA_PORT=9092"
rem The containers to start, and how the order events travel (activemq or kafka).
if "%INFRA%"=="" set "INFRA=mysql redis activemq kafka"
set "EVENTS_ARG="
if not "%ORDER_EVENTS%"=="" set "EVENTS_ARG=--shopcentral.order-events.transport=%ORDER_EVENTS%"
rem The second catalogue instance of second-catalog.cmd: the gateway's canary route sends to it.
if "%CATALOG2_PORT%"=="" set "CATALOG2_PORT=8091"
if "%JVM_ARGS%"=="" set "JVM_ARGS=-Xmx256m"
rem Where the config server finds the configuration: the local Git repository that config-repo.cmd makes, as
rem a file: URI (file:///C:/Users/asha/shopcentral/local-config-repo: three slashes, forward slashes). Set
rem CONFIG_GIT_URI to a remote repository (https://...) to use that one instead.
set "HERE=%CD:\=/%"
if "%CONFIG_GIT_URI%"=="" set "CONFIG_GIT_URI=file:///%HERE%/local-config-repo"
rem The key the config server decrypts {cipher} values with. This default is the CLASSROOM's key: it is
rem written here, so it protects nothing. A real key exists only in the environment of the config server.
if "%ENCRYPT_KEY%"=="" set "ENCRYPT_KEY=shopcentral-classroom-key-not-a-secret"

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
echo Starting the containers: %INFRA% (MySQL %MYSQL_PORT%, Redis %REDIS_PORT%, ActiveMQ %ACTIVEMQ_PORT% with its console on %ACTIVEMQ_CONSOLE_PORT%, Kafka %KAFKA_PORT%) ...
docker compose up -d --wait %INFRA%
if errorlevel 1 exit /b 1

if "%CONFIG_GIT_URI:~0,5%"=="file:" call config-repo.cmd
if errorlevel 1 exit /b 1

if not exist logs mkdir logs
if not "%ORDER_EVENTS%"=="" echo Order events travel over %ORDER_EVENTS%

rem The processes inherit the variables set above: each reads its own port, the config server's and the
rem registry's. The config server and the registry one after the other, and nothing else until each answers.
call :start config-server %CONFIG_PORT%
call :wait config-server %CONFIG_PORT%
if errorlevel 1 exit /b 1
call :start discovery-server %DISCOVERY_PORT%
call :wait discovery-server %DISCOVERY_PORT%
if errorlevel 1 exit /b 1
call :start catalog-service %CATALOG_PORT%
call :start pricing-service %PRICING_PORT%
call :start inventory-service %INVENTORY_PORT%
call :start notification-service %NOTIFICATION_PORT%
call :start order-service %ORDER_PORT%
call :start api-gateway %GATEWAY_PORT%
call :wait catalog-service %CATALOG_PORT%
if errorlevel 1 exit /b 1
call :wait pricing-service %PRICING_PORT%
if errorlevel 1 exit /b 1
call :wait inventory-service %INVENTORY_PORT%
if errorlevel 1 exit /b 1
call :wait notification-service %NOTIFICATION_PORT%
if errorlevel 1 exit /b 1
call :wait order-service %ORDER_PORT%
if errorlevel 1 exit /b 1
call :wait api-gateway %GATEWAY_PORT%
if errorlevel 1 exit /b 1
echo The shop: http://localhost:%GATEWAY_PORT%/api/products  (the gateway; give it ten seconds to learn where the services are)
echo The registry: http://localhost:%DISCOVERY_PORT%/
echo The configuration: http://localhost:%CONFIG_PORT%/order-service/default  from %CONFIG_GIT_URI%
echo The ActiveMQ console: http://localhost:%ACTIVEMQ_CONSOLE_PORT%/  (admin / admin)
exit /b 0

:wanted
rem Sets errorlevel 0 when the process is to be started: all of them, unless START names some.
if "%START%"=="" exit /b 0
echo  %START%  | findstr /C:" %1 " > nul
exit /b %errorlevel%

:start
call :wanted %1
if errorlevel 1 exit /b 0
rem A process that already answers is left alone, as run.sh does.
curl -fs http://localhost:%2/actuator/health > nul 2>&1
if not errorlevel 1 (
  echo %1 is already running on port %2
  exit /b 0
)
echo Starting %1 on port %2 ...
start "sbmc-%1" /min cmd /c "java %JVM_ARGS% -jar %1\target\%1.jar --server.port=%2 %EVENTS_ARG% %RUN_ARGS% > logs\%1.log 2>&1"
exit /b 0

:wait
call :wanted %1
if errorlevel 1 exit /b 0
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
