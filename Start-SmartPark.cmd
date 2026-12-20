@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul

set "FORCE_BUILD=0"
set "SERVICES_ONLY=0"
set "NO_PAUSE=0"
for %%A in (%*) do (
  if /i "%%~A"=="--build" set "FORCE_BUILD=1"
  if /i "%%~A"=="--services-only" set "SERVICES_ONLY=1"
  if /i "%%~A"=="--no-pause" set "NO_PAUSE=1"
)

docker info >nul 2>&1 || docker desktop start --timeout 120
if errorlevel 1 goto failed
if not exist .env python infra\scripts\init_env.py

set "RUNNING="
for /f "delims=" %%S in ('docker compose ps --status running --services 2^>nul ^| findstr /x "nginx"') do set "RUNNING=1"

if "%FORCE_BUILD%"=="1" (
  docker compose up -d --build --wait nginx
) else if defined RUNNING (
  echo May chu dang chay - cap nhat IP LAN va xuat ma QR...
) else (
  docker compose up -d --build --wait nginx
)
if errorlevel 1 goto failed

if "%SERVICES_ONLY%"=="1" exit /b 0
python -X utf8 infra\scripts\connect_qr.py %*
if errorlevel 1 goto failed
if "%NO_PAUSE%"=="0" (
  echo.
  pause
)
exit /b 0
:failed
echo Smart Park startup failed.
pause
exit /b 1
