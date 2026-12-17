@echo off
rem Builds proto.jar. Needs only a JDK (version 9 or later); no library is used.
setlocal
cd /d "%~dp0"
if exist build rmdir /s /q build
mkdir build\main build\test
dir /s /b src\main\java\*.java > build\main-sources.txt
dir /s /b src\test\java\*.java > build\test-sources.txt
javac -encoding UTF-8 --release 8 -Xlint:-options -d build\main @build\main-sources.txt || exit /b 1
javac -encoding UTF-8 --release 8 -Xlint:-options -cp build\main -d build\test @build\test-sources.txt || exit /b 1
xcopy /e /q /y src\main\resources build\main\ > nul
echo Main-Class: proto.Main> build\manifest.txt
jar cfm proto.jar build\manifest.txt -C build\main . || exit /b 1
echo built proto.jar
