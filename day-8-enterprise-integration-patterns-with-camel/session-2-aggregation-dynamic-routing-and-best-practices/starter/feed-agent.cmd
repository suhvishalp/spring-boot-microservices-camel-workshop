@echo off
rem D8-S2 Lab 4: the stand-alone Camel application. One route on Camel Main, no Spring Boot: it watches
rem feeds\agent\outbox and posts each JSON feed file to the catalogue's API, POST /api/supplier-feeds/{supplier}.
rem
rem   feed-agent.cmd                 start it here, in this window; Ctrl+C stops it
rem   copy feeds\northfield.json feeds\agent\outbox\      (in a second window) and watch the first
rem
rem Needs catalog-service to be running (run.cmd) and the JAR to be built (run.cmd --build). The same
rem CATALOG_PORT as there, if you moved it. JVM_ARGS as for the services; this program is content with -Xmx64m.
rem In PowerShell type .\feed-agent.cmd.
setlocal
cd /d "%~dp0"

if "%CATALOG_PORT%"=="" set "CATALOG_PORT=8081"
if "%JVM_ARGS%"=="" set "JVM_ARGS=-Xmx64m"

if exist feed-agent\target\feed-agent.jar goto run
echo Building feed-agent ...
call mvnw.cmd -q -DskipTests package -pl feed-agent
if errorlevel 1 exit /b 1

:run
if not exist feeds\agent\outbox mkdir feeds\agent\outbox
echo feed-agent: watching feeds\agent\outbox, delivering to http://localhost:%CATALOG_PORT%. Ctrl+C stops it.
rem The libraries are beside the JAR, in feed-agent\target\lib; the JAR's manifest names them.
java %JVM_ARGS% -jar feed-agent\target\feed-agent.jar
