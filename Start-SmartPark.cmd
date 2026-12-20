@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul

set "FORCE_BUILD=0"
set "SERVICES_ONLY=0"
set "NO_PAUSE=0"
set "NO_TUNNEL=0"
for %%A in (%*) do (
  if /i "%%~A"=="--build" set "FORCE_BUILD=1"
  if /i "%%~A"=="--services-only" set "SERVICES_ONLY=1"
  if /i "%%~A"=="--no-pause" set "NO_PAUSE=1"
  if /i "%%~A"=="--no-tunnel" set "NO_TUNNEL=1"
)

docker info >nul 2>&1 || docker desktop start --timeout 120
if errorlevel 1 goto failed
if not exist .env python infra\scripts\init_env.py

set "RUNNING="
for /f "delims=" %%S in ('docker compose ps --status running --services 2^>nul ^| findstr /x "nginx"') do set "RUNNING=1"

if "%FORCE_BUILD%"=="1" (
  docker compose up -d --build --wait nginx
) else if defined RUNNING (
  echo May chu dang chay - cap nhat du lieu ngay hom nay, IP LAN va xuat ma QR...
  docker compose exec -T api python -m app.scripts.seed >nul 2>&1
  docker compose exec -T api python -m app.scripts.refresh_sample_live
) else (
  docker compose up -d --build --wait nginx
)
if errorlevel 1 goto failed

if "%NO_TUNNEL%"=="0" (
  set "TUNNEL_UP="
  for /f "delims=" %%S in ('docker compose --profile tunnel ps --status running --services 2^>nul ^| findstr /x "tunnel"') do set "TUNNEL_UP=1"
  if not defined TUNNEL_UP (
    echo Dang bat Cloudflare Quick Tunnel cho SePay Webhook...
    docker compose --profile tunnel up -d --build tunnel >nul 2>&1
    if errorlevel 1 echo [Canh bao] Khong bat duoc Cloudflare Tunnel - may chu LAN van hoat dong binh thuong.
  )
)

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
