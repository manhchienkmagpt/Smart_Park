#!/bin/sh
set -e
alembic upgrade head
if [ "${RUN_SEED:-false}" = "true" ]; then
  python -m app.scripts.seed
fi
if [ "${REFRESH_SAMPLE_TODAY:-false}" = "true" ]; then
  python -m app.scripts.refresh_sample_live
fi
# --proxy-headers: lấy IP thật từ Nginx (API không mở cổng ra ngoài, chỉ Nginx gọi tới)
exec uvicorn app.main:app --host 0.0.0.0 --port 8000 --proxy-headers --forwarded-allow-ips="*" \
  --no-server-header
