@echo off
rem Starts Strides Market Intelligence on this PC: database, API (port 8080) and web app (port 5173).
setlocal
set TOOLS=D:\Technoboost\tools
set APP=D:\Technoboost\Claude code\Strides
set JAVA_HOME=%TOOLS%\jdk-25.0.5.1+2
set PATH=%JAVA_HOME%\bin;%PATH%
set TMP=%TOOLS%\tmp
set TEMP=%TOOLS%\tmp
set MAVEN_USER_HOME=%TOOLS%\m2
set MAVEN_OPTS=-Dmaven.repo.local=%TOOLS%\m2\repository -Djava.io.tmpdir=%TOOLS%\tmp
set npm_config_cache=%TOOLS%\npm-cache

echo [1/3] Database...
"%TOOLS%\pgsql17\bin\pg_ctl.exe" -D "%TOOLS%\pgdata" status >nul 2>&1
if errorlevel 1 (
  "%TOOLS%\pgsql17\bin\pg_ctl.exe" -D "%TOOLS%\pgdata" -l "%TOOLS%\pgdata.log" start
) else (
  echo     already running
)

echo [2/3] API on http://localhost:8080 ...
netstat -ano | findstr /R /C:":8080 .*LISTENING" >nul
if errorlevel 1 (
  start "Strides API (close to stop)" /D "%APP%\backend" cmd /k ""%APP%\backend\mvnw.cmd" spring-boot:run"
) else (
  echo     already running
)

echo [3/3] Web app on http://localhost:5173 ...
netstat -ano | findstr /R /C:":5173 .*LISTENING" >nul
if errorlevel 1 (
  if not exist "%APP%\frontend\node_modules" (
    pushd "%APP%\frontend" & call npm install & popd
  )
  start "Strides Web (close to stop)" /D "%APP%\frontend" cmd /k npm run dev
) else (
  echo     already running
)

echo.
echo Waiting for the API to finish starting (about 30-60 seconds)...
:wait
timeout /t 5 /nobreak >nul
netstat -ano | findstr /R /C:":8080 .*LISTENING" >nul
if errorlevel 1 goto wait
start "" http://localhost:5173
echo Opened http://localhost:5173  - sign in as admin@technoboost.com / Admin@123
echo To stop everything, run STOP-APP.bat
pause
