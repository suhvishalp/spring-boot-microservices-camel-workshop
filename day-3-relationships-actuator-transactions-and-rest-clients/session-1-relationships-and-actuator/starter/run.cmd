@echo off
rem Starts ShopCentral on Windows: the infrastructure with Docker Compose, then the application.
rem
rem   run.cmd            start (builds the JAR first when it is missing)
rem   run.cmd --build    build again, then start
rem   stop.cmd           stop the application; the database keeps running (stop.cmd --all stops it too)
rem
rem Every port can be set from outside:
rem   set MYSQL_PORT=13306
rem   set SERVER_PORT=18080
rem   run.cmd
rem Each application runs in a minimised window of its own, named sbmc-<name>; its log is in logs\.
setlocal
cd /d "%~dp0"

if "%MYSQL_PORT%"=="" set MYSQL_PORT=3306
if "%SERVER_PORT%"=="" set SERVER_PORT=8080

if "%1"=="--build" goto build
if not exist shopcentral-app\target\shopcentral.jar goto build
goto infrastructure

:build
echo Building (tests skipped; mvnw verify runs them) ...
call mvnw.cmd -q -DskipTests package
if errorlevel 1 exit /b 1

:infrastructure
echo Starting MySQL on port %MYSQL_PORT% ...
docker compose up -d --wait
if errorlevel 1 exit /b 1

if not exist logs mkdir logs

call :start shopcentral shopcentral-app\target\shopcentral.jar %SERVER_PORT%
call :wait shopcentral %SERVER_PORT%
endlocal
exit /b 0

:start
echo Starting %1 on port %3 ...
start "sbmc-%1" /min cmd /c "java -jar %2 --server.port=%3 %RUN_ARGS% > logs\%1.log 2>&1"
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
timeout /t 1 /nobreak > nul
goto waitloop
