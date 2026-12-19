@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
call Start-SmartPark.cmd --services-only
if errorlevel 1 exit /b 1
python -X utf8 infra\scripts\start_android.py %*
if errorlevel 1 (
  echo Android startup failed. Check the SDK, park35 and Docker Desktop.
  pause
  exit /b 1
)
exit /b 0
