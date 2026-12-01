@ECHO OFF
REM GaragePro Maven bootstrap for Windows.
REM Uses "mvn" from PATH when available; otherwise downloads Apache Maven 3.9.9 once into %USERPROFILE%\.garagepro\maven and uses that.
SETLOCAL
SET "MVN_VERSION=3.9.9"
SET "MVN_HOME=%USERPROFILE%\.garagepro\maven\apache-maven-%MVN_VERSION%"
SET "PROJECT_DIR=%~dp0"

where mvn >nul 2>nul
IF %ERRORLEVEL% EQU 0 (
  mvn -f "%PROJECT_DIR%pom.xml" %*
  EXIT /B %ERRORLEVEL%
)

IF NOT EXIST "%MVN_HOME%\bin\mvn.cmd" (
  ECHO Maven not found on PATH - downloading Apache Maven %MVN_VERSION% ...
  IF NOT EXIST "%USERPROFILE%\.garagepro\maven" mkdir "%USERPROFILE%\.garagepro\maven"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; $zip=Join-Path $env:TEMP 'garagepro-maven.zip'; Invoke-WebRequest -UseBasicParsing 'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%MVN_VERSION%/apache-maven-%MVN_VERSION%-bin.zip' -OutFile $zip; Expand-Archive -Force $zip (Join-Path $env:USERPROFILE '.garagepro\maven'); Remove-Item $zip"
  IF %ERRORLEVEL% NEQ 0 (
    ECHO Could not download Maven. Install Maven 3.9+ manually and re-run. 1>&2
    EXIT /B 1
  )
)
"%MVN_HOME%\bin\mvn.cmd" -f "%PROJECT_DIR%pom.xml" %*
EXIT /B %ERRORLEVEL%
