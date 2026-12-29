@REM ----------------------------------------------------------------------------
@REM Apache Maven Wrapper startup script (Windows)
@REM
@REM First-run behavior: this script will download the Maven Wrapper JAR
@REM (~60KB) from Maven Central into .mvn/wrapper/ and then use it to download
@REM the full Maven distribution.
@REM
@REM Required: Java 17 or newer on PATH (or JAVA_HOME set).
@REM ----------------------------------------------------------------------------

@echo off
@REM set title of command window
title Maven Wrapper

@REM Avoid leaking environment variables to the system
setlocal

set ERROR_CODE=0

@REM Decide JVM
if not "%JAVA_HOME%"=="" goto OkJHome
set "MAVEN_JAVA_EXE=java.exe"
goto chkMHome

:OkJHome
if exist "%JAVA_HOME%\bin\java.exe" (
    set "MAVEN_JAVA_EXE=%JAVA_HOME%\bin\java.exe"
    goto chkMHome
)
echo ERROR: JAVA_HOME is set to "%JAVA_HOME%" but %%JAVA_HOME%%\bin\java.exe does not exist.
goto error

:chkMHome
set "MAVEN_PROJECTBASEDIR=%~dp0"
@REM strip trailing backslash
if "%MAVEN_PROJECTBASEDIR:~-1%"=="\" set "MAVEN_PROJECTBASEDIR=%MAVEN_PROJECTBASEDIR:~0,-1%"

set "WRAPPER_JAR=%MAVEN_PROJECTBASEDIR%\.mvn\wrapper\maven-wrapper.jar"
set "DOWNLOAD_URL=https://repo.maven.apache.org/maven2/org/apache/maven/wrapper/maven-wrapper/3.3.2/maven-wrapper-3.3.2.jar"

if not exist "%WRAPPER_JAR%" (
    echo Downloading Maven Wrapper ...
    powershell -NoProfile -Command "$ErrorActionPreference='Stop'; [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -UseBasicParsing -Uri $env:DOWNLOAD_URL -OutFile ($env:WRAPPER_JAR + '.tmp'); Move-Item -Force -LiteralPath ($env:WRAPPER_JAR + '.tmp') -Destination $env:WRAPPER_JAR"
    if errorlevel 1 goto error
)

"%MAVEN_JAVA_EXE%" %MAVEN_OPTS% -classpath "%WRAPPER_JAR%" "-Dmaven.multiModuleProjectDirectory=%MAVEN_PROJECTBASEDIR%" org.apache.maven.wrapper.MavenWrapperMain %*
exit /b %ERRORLEVEL%

:error
exit /b 1
