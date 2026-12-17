@echo off
rem Stops the Strides web app (5173), API (8080) and the local database.
set TOOLS=D:\Technoboost\tools
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /R /C:":5173 .*LISTENING"') do taskkill /PID %%p /T /F >nul 2>&1
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /R /C:":8080 .*LISTENING"') do taskkill /PID %%p /T /F >nul 2>&1
"%TOOLS%\pgsql17\bin\pg_ctl.exe" -D "%TOOLS%\pgdata" stop -m fast
echo Stopped. Your data stays in %TOOLS%\pgdata and is there next time you start.
pause
