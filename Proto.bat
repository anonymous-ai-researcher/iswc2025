@echo off
rem Windows: double-click to open the window of Proto.
cd /d "%~dp0"
where javaw > nul 2> nul
if errorlevel 1 (
  echo Java was not found. Install a Java runtime, version 8 or later, for instance from https://adoptium.net
  echo and start this file again.
  pause
  exit /b 1
)
start "" javaw -jar "%~dp0proto.jar"
