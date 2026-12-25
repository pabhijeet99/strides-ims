@echo off
rem Stops the Strides web app (5173) and API (8080).
rem PostgreSQL is a shared Windows service, so it is left running; your data stays in it.
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /R /C:":5173 .*LISTENING"') do taskkill /PID %%p /T /F >nul 2>&1
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /R /C:":8080 .*LISTENING"') do taskkill /PID %%p /T /F >nul 2>&1
echo Stopped the web app and API. PostgreSQL is still running.
pause
