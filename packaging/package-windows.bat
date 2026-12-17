@echo off
rem Windows: builds a self-contained application in packaging\out\Proto that needs no installed Java.
rem Needs a JDK 17 or later (for jpackage). Start it with packaging\out\Proto\Proto.exe.
rem For an installer (Proto-2.0.exe) replace "app-image" by "exe"; that needs the WiX Toolset 3.
setlocal
cd /d "%~dp0\.."
if not exist proto.jar call build.bat
if exist packaging\in rmdir /s /q packaging\in
if exist packaging\out rmdir /s /q packaging\out
mkdir packaging\in
copy /y proto.jar packaging\in\ > nul
jpackage --type app-image --name Proto --app-version 2.0 --input packaging\in --main-jar proto.jar --main-class proto.Main --dest packaging\out || exit /b 1
echo created packaging\out\Proto (start: packaging\out\Proto\Proto.exe)
