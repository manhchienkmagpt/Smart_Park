"""Giới hạn tần suất theo IP cho các endpoint xác thực (ASVS 2.4.1, 6.3.1).

Bộ đếm trong bộ nhớ, phù hợp khi chạy 1 tiến trình API; Nginx bổ sung limit_req ở lớp ngoài.
"""

import threading
import time
from collections import defaultdict, deque

from fastapi import Request

from app.core.config import settings
from app.core.errors import AppError


class SlidingWindowLimiter:
    def __init__(self) -> None:
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def hit(self, key: str, limit: int, window_seconds: float) -> bool:
        now = time.monotonic()
        with self._lock:
            q = self._hits[key]
            while q and q[0] <= now - window_seconds:
                q.popleft()
            if len(q) >= limit:
                return False
            q.append(now)
            return True

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()


limiter = SlidingWindowLimiter()


def client_ip(request: Request) -> str:
    # uvicorn --proxy-headers đã thay client bằng IP thật từ Nginx
    return request.client.host if request.client else "unknown"


def auth_rate_limit(request: Request) -> None:
    key = f"auth:{client_ip(request)}"
    if not limiter.hit(key, settings.AUTH_RATE_LIMIT_PER_MINUTE, 60):
        raise AppError(429, "RATE_LIMITED", "Quá nhiều yêu cầu, vui lòng thử lại sau",
                       headers={"Retry-After": "60"})
