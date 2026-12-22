@echo off
setlocal
cd /d "%~dp0app" || exit /b 1
"..\runtime\bin\java.exe" -Dfile.encoding=UTF-8 -jar Subnote.jar --check
set "result=%errorlevel%"
if not "%result%"=="0" echo Check failed. Please extract all files to a writable folder.
pause
exit /b %result%
