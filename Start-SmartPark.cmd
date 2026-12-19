@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
docker info >nul 2>&1 || docker desktop start --timeout 120
if errorlevel 1 goto failed
if not exist .env python infra\scripts\init_env.py
docker compose up -d --build --wait nginx
if errorlevel 1 goto failed
if /i "%~1"=="--services-only" exit /b 0
python -X utf8 infra\scripts\iphone.py %*
if errorlevel 1 goto failed
exit /b 0
:failed
echo Smart Park startup failed.
pause
exit /b 1
