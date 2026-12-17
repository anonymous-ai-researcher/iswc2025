@echo off
rem Reproduces Example 1 of the paper and compares the result with the stated one.
cd /d "%~dp0"
java -Dfile.encoding=UTF-8 -jar proto.jar examples\example-1.dl examples\example-1.forget.txt "%TEMP%\proto-example-1.txt" > nul || exit /b 1
echo Result:
type "%TEMP%\proto-example-1.txt"
fc /w "%TEMP%\proto-example-1.txt" examples\example-1.expected.txt > nul
if errorlevel 1 (echo MISMATCH with examples\example-1.expected.txt) else (echo MATCH: this is the result stated in Example 1 of the paper.)
pause
