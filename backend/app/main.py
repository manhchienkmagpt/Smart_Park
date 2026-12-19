import asyncio
import logging
from contextlib import asynccontextmanager

from fastapi import APIRouter, FastAPI, Request
from sqlalchemy import text

from app.api import analytics
from app.api import map as park_map
from app.api import admin, archive, auth, me, park, payments, staff
from app.core.config import settings
from app.core.database import engine
from app.core.errors import install_error_handlers
from app.core.qr import get_qr_signer
from app.services import events, sweeper

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")


@asynccontextmanager
async def lifespan(_: FastAPI):
    get_qr_signer()  # tạo/nạp khoá ký QR ngay khi khởi động
    task = asyncio.create_task(sweeper.run())
    try:
        yield
    finally:
        task.cancel()
        await asyncio.gather(task, return_exceptions=True)
        await engine.dispose()


app = FastAPI(
    title="Smart Amusement Park API",
    description="Hệ thống quản lý và trải nghiệm công viên giải trí thông minh tích hợp bảo mật "
    "(Argon2id, JWT, HTTPS/TLS, RBAC, QR ký số Ed25519 chống replay).",
    version="1.0.0",
    lifespan=lifespan,
    docs_url="/docs" if settings.ENABLE_DOCS else None,
    redoc_url=None,
    openapi_url="/api/openapi.json" if settings.ENABLE_DOCS else None,
)
install_error_handlers(app)


@app.middleware("http")
async def security_headers(request: Request, call_next):
    response = await call_next(request)
    # API trả dữ liệu cá nhân → không cache (ASVS 14.3.2)
    response.headers.setdefault("Cache-Control", "no-store")
    response.headers.setdefault("X-Content-Type-Options", "nosniff")
    return response


api = APIRouter(prefix="/api/v1")


@api.get("/health", tags=["health"])
async def health():
    async with engine.connect() as conn:
        await conn.execute(text("SELECT 1"))
    return {"status": "ok"}


for module in (auth, me, park, staff, admin, events, payments, archive, park_map, analytics):
    api.include_router(module.router)
app.include_router(api)
