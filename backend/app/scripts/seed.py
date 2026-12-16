"""Dữ liệu mẫu cho demo. Idempotent: chạy nhiều lần không tạo trùng.

Mật khẩu tài khoản mẫu lấy từ biến môi trường SEED_*_PASSWORD (không hard-code).
"""

import asyncio
import os
import sys
from datetime import time, timedelta

from sqlalchemy import select

from app.core.database import SessionLocal
from app.core.security import hash_password, password_policy_error
from app.core.timeutil import park_datetime, park_today
from app.models import Ride, RideSlot, TicketType, User, Wallet

TICKET_TYPES = [
    ("ADULT", "Vé người lớn", "Vào cổng cả ngày, áp dụng từ 140cm", 250_000),
    ("CHILD", "Vé trẻ em", "Trẻ em cao 100cm - dưới 140cm", 150_000),
    ("VIP", "Vé VIP", "Vào cổng cả ngày + ưu tiên 3 trò chơi", 500_000),
]

RIDES = [
    (
        "Tàu lượn Siêu tốc",
        "Tàu lượn tốc độ 90km/h với 3 vòng xoắn",
        "Vùng Phiêu lưu",
        140, 5, 24, 30_000,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/0/00/Loop_and_launch_tube_close-up%2C_The_Incredible_Hulk_Coaster%2C_July_2006_-_ThrillZing.jpg/960px-Loop_and_launch_tube_close-up%2C_The_Incredible_Hulk_Coaster%2C_July_2006_-_ThrillZing.jpg",
    ),
    (
        "Đu quay Khổng lồ",
        "Ngắm toàn cảnh công viên từ độ cao 60m",
        "Vùng Trung tâm",
        None, 15, 40, 0,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/4/46/Illuminated_Ferris_wheel_at_dusk_in_Vientiane%2C_Laos.jpg/960px-Illuminated_Ferris_wheel_at_dusk_in_Vientiane%2C_Laos.jpg",
    ),
    (
        "Thác nước Mạo hiểm",
        "Thuyền vượt thác cao 15m",
        "Vùng Nước",
        120, 8, 16, 20_000,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f5/Walibi_World_-_Crazy_River_2.JPG/960px-Walibi_World_-_Crazy_River_2.JPG",
    ),
    (
        "Nhà ma Bí ẩn",
        "Hành trình trong ngôi nhà bị ám",
        "Vùng Bí ẩn",
        120, 10, 12, 15_000,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e6/CMP_2113-1400x934.jpg/960px-CMP_2113-1400x934.jpg",
    ),
    (
        "Xe điện Đụng",
        "Lái xe điện đụng vui nhộn",
        "Vùng Gia đình",
        110, 6, 20, 0,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f4/D%C3%BClmen%2C_Dreifaltigkeitskirmes_--_2018_--_2616.jpg/960px-D%C3%BClmen%2C_Dreifaltigkeitskirmes_--_2018_--_2616.jpg",
    ),
    (
        "Vòng quay Ngựa gỗ",
        "Vòng quay cổ điển cho cả gia đình",
        "Vùng Gia đình",
        None, 5, 30, 0,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/6/62/Night_time_merry-go-round_%2816973340648%29.jpg/960px-Night_time_merry-go-round_%2816973340648%29.jpg",
    ),
]


async def _ensure_user(db, email: str, name: str, role: str, env_key: str) -> None:
    if (await db.execute(select(User).where(User.email == email))).scalar_one_or_none():
        return
    password = os.environ.get(env_key)
    if not password:
        print(f"  ! Bỏ qua {email}: thiếu biến môi trường {env_key}")
        return
    err = password_policy_error(password, email)
    if err:
        raise SystemExit(f"{env_key}: {err}")
    user = User(email=email, password_hash=await hash_password(password), full_name=name, role=role)
    db.add(user)
    await db.flush()
    db.add(Wallet(user_id=user.id, balance=1_000_000 if role == "VISITOR" else 0))
    print(f"  + {role:7} {email}")


async def main() -> int:
    async with SessionLocal() as db:
        print("Seeding users...")
        await _ensure_user(db, "admin@park.local", "Quản trị viên", "ADMIN", "SEED_ADMIN_PASSWORD")
        await _ensure_user(db, "staff@park.local", "Nhân viên Cổng", "STAFF", "SEED_STAFF_PASSWORD")
        await _ensure_user(db, "visitor@park.local", "Nguyễn Văn Khách", "VISITOR",
                           "SEED_VISITOR_PASSWORD")

        print("Seeding ticket types...")
        for code, name, desc, price in TICKET_TYPES:
            if not (await db.execute(select(TicketType).where(TicketType.code == code))).scalar_one_or_none():
                db.add(TicketType(code=code, name=name, description=desc, price=price))

        print("Seeding rides and slots...")
        today = park_today()
        for name, desc, zone, min_h, dur, cap, price, img_url in RIDES:
            ride = (await db.execute(select(Ride).where(Ride.name == name))).scalar_one_or_none()
            if ride is None:
                ride = Ride(name=name, description=desc, zone=zone, min_height_cm=min_h,
                            duration_minutes=dur, capacity_per_run=cap, price=price,
                            image_url=img_url)
                db.add(ride)
                await db.flush()
            elif not ride.image_url or "picsum.photos" in ride.image_url:
                ride.image_url = img_url
            for d in range(7):
                day = today + timedelta(days=d)
                existing = set((await db.execute(
                    select(RideSlot.start_at).where(RideSlot.ride_id == ride.id))).scalars())
                cur = park_datetime(day, time(9, 0))
                end = park_datetime(day, time(21, 0))
                while cur < end:
                    if cur not in existing:
                        db.add(RideSlot(ride_id=ride.id, start_at=cur,
                                        end_at=cur + timedelta(minutes=dur), capacity=cap))
                    cur += timedelta(minutes=30)
        await db.commit()
    print("Seed completed.")
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
