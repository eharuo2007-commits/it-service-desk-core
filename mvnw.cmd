@echo off
setlocal
set "MAVEN_VERSION=3.9.9"
set "WRAPPER_BASE=%USERPROFILE%\.m2\wrapper\dists\apache-maven-%MAVEN_VERSION%"
set "MVN_CMD=%WRAPPER_BASE%\apache-maven-%MAVEN_VERSION%\bin\mvn.cmd"
set "DIST_URL=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%MAVEN_VERSION%/apache-maven-%MAVEN_VERSION%-bin.zip"

where mvn.cmd >nul 2>nul
if %ERRORLEVEL% EQU 0 (
  call mvn.cmd %*
  exit /b %ERRORLEVEL%
)

if not exist "%MVN_CMD%" (
  echo Baixando Apache Maven %MAVEN_VERSION%...
  if not exist "%WRAPPER_BASE%" mkdir "%WRAPPER_BASE%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri '%DIST_URL%' -OutFile '%WRAPPER_BASE%\maven.zip'; Expand-Archive -Path '%WRAPPER_BASE%\maven.zip' -DestinationPath '%WRAPPER_BASE%' -Force; Remove-Item '%WRAPPER_BASE%\maven.zip' -Force"
  if errorlevel 1 (
    echo Falha ao baixar Apache Maven %MAVEN_VERSION%.
    exit /b 1
  )
)

call "%MVN_CMD%" %*
exit /b %ERRORLEVEL%
