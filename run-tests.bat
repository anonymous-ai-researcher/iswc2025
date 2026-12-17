@echo off
rem Runs the tests: the examples of the paper, and the semantic checks on finite interpretations.
cd /d "%~dp0"
if not exist build\test call build.bat
java -Dfile.encoding=UTF-8 -cp build\main;build\test proto.PaperExamples || exit /b 1
java -Dfile.encoding=UTF-8 -cp build\main;build\test proto.SemanticChecks 2026 3000 || exit /b 1
java -Dfile.encoding=UTF-8 -cp build\main;build\test proto.SimplifyChecks 2026 3000 || exit /b 1
