@echo off
rem Starts Strides Market Intelligence on this PC: database, API (port 8080) and web app (port 5173).
rem All paths are relative to this script, so the project folder can live anywhere.
rem Optional: set JAVA_HOME to a JDK 25 first; otherwise the java on PATH is used.
setlocal
set "APP=%~dp0"
if "%APP:~-1%"=="\" set "APP=%APP:~0,-1%"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"

where java >nul 2>&1
if errorlevel 1 (
  echo Java was not found. Install JDK 25 or set JAVA_HOME, then run this again.
  pause
  exit /b 1
)
where npm >nul 2>&1
if errorlevel 1 (
  echo Node.js/npm was not found. Install Node.js, then run this again.
  pause
  exit /b 1
)

echo [1/3] Database on port 5432...
netstat -ano | findstr /R /C:":5432 .*LISTENING" >nul
if errorlevel 1 (
  rem Start the first installed PostgreSQL Windows service, e.g. postgresql-x64-18.
  for /f "tokens=2 delims=:" %%s in ('sc query state^= all ^| findstr /I /C:"SERVICE_NAME: postgresql"') do net start %%s
  netstat -ano | findstr /R /C:":5432 .*LISTENING" >nul
  if errorlevel 1 (
    echo     PostgreSQL is not running. Start its service as administrator, or run
    echo     "docker compose up -d" in the backend folder, then run this again.
    pause
    exit /b 1
  )
) else (
  echo     already running
)

echo [2/3] API on http://localhost:8080 ...
netstat -ano | findstr /R /C:":8080 .*LISTENING" >nul
if errorlevel 1 (
  start "Strides API (close to stop)" /D "%APP%\backend" cmd /k mvnw.cmd spring-boot:run
) else (
  echo     already running
)

echo [3/3] Web app on http://localhost:5173 ...
netstat -ano | findstr /R /C:":5173 .*LISTENING" >nul
if errorlevel 1 (
  if not exist "%APP%\frontend\node_modules" (
    pushd "%APP%\frontend"
    call npm install
    popd
  )
  start "Strides Web (close to stop)" /D "%APP%\frontend" cmd /k npm run dev
) else (
  echo     already running
)

echo.
echo Waiting for the API to finish starting (about 30-60 seconds)...
set /a TRIES=0
:wait
timeout /t 5 /nobreak >nul
netstat -ano | findstr /R /C:":8080 .*LISTENING" >nul
if not errorlevel 1 goto ready
set /a TRIES+=1
if %TRIES% lss 36 goto wait
echo The API did not start within 3 minutes. Check the "Strides API" window for errors.
pause
exit /b 1

:ready
start "" http://localhost:5173
echo Opened http://localhost:5173  - sign in as admin@technoboost.com / Admin@123
echo To stop the app, run STOP-APP.bat
pause
