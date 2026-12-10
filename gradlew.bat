@echo off
setlocal
set VERSION=8.11.1
where gradle >nul 2>nul
if %ERRORLEVEL%==0 (
  for /f "tokens=2" %%V in ('gradle --version ^| findstr /B "Gradle "') do set INSTALLED=%%V
  if "%INSTALLED%"=="%VERSION%" (
    gradle %*
    exit /b
  )
)
set BASE=%USERPROFILE%\.gradle\wrapper\dists\hotspot-gradle-%VERSION%
set DIST=%BASE%\gradle-%VERSION%
if not exist "%DIST%\bin\gradle.bat" (
  if not exist "%BASE%" mkdir "%BASE%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip' -OutFile '%BASE%\gradle.zip'; Expand-Archive -Force '%BASE%\gradle.zip' '%BASE%'; Remove-Item '%BASE%\gradle.zip'"
  if errorlevel 1 exit /b %ERRORLEVEL%
)
call "%DIST%\bin\gradle.bat" %*
exit /b %ERRORLEVEL%
