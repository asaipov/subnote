@echo off
cd /d "%~dp0"
if defined JAVA_HOME (
  "%JAVA_HOME%\bin\java.exe" -jar Subnote.jar %*
) else (
  java -jar Subnote.jar %*
)
if errorlevel 1 pause
