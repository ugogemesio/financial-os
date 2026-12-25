@echo off
set MAVEN_VERSION=3.9.11
if "%MAVEN_USER_HOME%"=="" set MAVEN_USER_HOME=%USERPROFILE%\.m2
set MAVEN_BIN=%MAVEN_USER_HOME%\wrapper\dists\apache-maven-%MAVEN_VERSION%\apache-maven-%MAVEN_VERSION%\bin\mvn.cmd
if not exist "%MAVEN_BIN%" (
  echo Bootstrap Maven 3.9.11 with the official distribution before running this script.
  exit /b 1
)
call "%MAVEN_BIN%" %*
