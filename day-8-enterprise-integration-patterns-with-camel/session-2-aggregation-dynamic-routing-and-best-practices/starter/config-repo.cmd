@echo off
rem Makes the configuration repository the config server reads: a local Git repository, so that the course
rem works without a network. The files come from the folder config-repo\ of this project.
rem
rem   config-repo.cmd            make local-config-repo\ (branch main, one commit) if it is not there yet
rem   config-repo.cmd --reset    throw it away and make it again from config-repo\
rem
rem run.cmd calls this. Afterwards local-config-repo\ is yours: change a file there, commit, and the config
rem server serves the commit with its next answer:
rem   cd local-config-repo
rem   git commit -am "Bulk discount 8%%"
rem In PowerShell type .\config-repo.cmd. Needs git.
setlocal
cd /d "%~dp0"

set "TARGET=local-config-repo"

if "%~1"=="--reset" if exist "%TARGET%" rmdir /s /q "%TARGET%"

if exist "%TARGET%\.git" (
  echo The configuration repository is there: %TARGET%. --reset makes it again.
  exit /b 0
)

if not exist "%TARGET%" mkdir "%TARGET%"
copy /y config-repo\*.yml "%TARGET%\" > nul
git -C "%TARGET%" init -q -b main
if errorlevel 1 exit /b 1
git -C "%TARGET%" add -A
rem A name for the commits of this repository only; nothing is signed and nothing is pushed.
git -C "%TARGET%" -c user.name="ShopCentral" -c user.email="config@shopcentral.example" -c commit.gpgsign=false commit -q -m "The configuration of ShopCentral"
if errorlevel 1 exit /b 1
git -C "%TARGET%" config user.name "ShopCentral"
git -C "%TARGET%" config user.email "config@shopcentral.example"
git -C "%TARGET%" config commit.gpgsign false
echo Made the configuration repository: %CD%\%TARGET%
exit /b 0
