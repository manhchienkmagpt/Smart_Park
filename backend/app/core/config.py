from datetime import time

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Cấu hình đọc từ biến môi trường (ASVS 13.3: bí mật không nằm trong mã nguồn)."""

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    ENV: str = "development"  # development | test | production
    DATABASE_URL: str = "postgresql+asyncpg://park:park@db:5432/park"

    # JWT (ASVS 9.1.2: chỉ cho phép một thuật toán HS256)
    JWT_SECRET: str = Field(min_length=32)
    JWT_ISSUER: str = "park-api"
    JWT_AUDIENCE: str = "park-app"
    ACCESS_TOKEN_TTL_SECONDS: int = 900
    REFRESH_TOKEN_TTL_DAYS: int = 7

    # Quên mật khẩu bằng OTP
    OTP_PEPPER: str = Field(min_length=32)
    OTP_TTL_SECONDS: int = 600
    OTP_MAX_ATTEMPTS: int = 5

    # Chống brute force
    LOGIN_MAX_FAILURES: int = 5
    LOCKOUT_MINUTES: int = 15
    AUTH_RATE_LIMIT_PER_MINUTE: int = 30

    # Argon2id (có thể tăng khi phần cứng mạnh hơn)
    ARGON2_TIME_COST: int = 3
    ARGON2_MEMORY_COST_KIB: int = 65536
    ARGON2_PARALLELISM: int = 4

    # QR ký số Ed25519
    QR_PRIVATE_KEY_PATH: str = "/keys/qr_ed25519.pem"
    QR_TTL_SECONDS: int = 60
    QR_CLOCK_SKEW_SECONDS: int = 5

    # Nghiệp vụ công viên
    PARK_TIMEZONE: str = "Asia/Ho_Chi_Minh"
    PARK_DEFAULT_OPEN: time = time(8, 0)
    PARK_DEFAULT_CLOSE: time = time(22, 0)
    # Demo switch: bỏ qua giới hạn giờ vào/ra cổng; ngày nghỉ vẫn được tôn trọng.
    PARK_ENFORCE_OPENING_HOURS: bool = True

    # Email (Mailpit khi demo). Để trống => lưu vào bộ nhớ (dùng cho test)
    SMTP_HOST: str = ""
    SMTP_PORT: int = 1025
    MAIL_FROM: str = "no-reply@park.local"

    ALLOW_LEGACY_MOCK_TOPUP: bool = False
    PAYMENT_SIMULATION: bool = False
    PAYMENT_ENCRYPTION_KEY: str = ""
    PAYMENT_PUBLIC_URL: str = ""
    ENABLE_DOCS: bool = True


settings = Settings()
