"""Dữ liệu mẫu cho demo. Idempotent: chạy nhiều lần không tạo trùng.

Mật khẩu tài khoản mẫu lấy từ biến môi trường SEED_*_PASSWORD (không hard-code).
"""

import asyncio
import os
import secrets
import sys
from datetime import time, timedelta

from sqlalchemy import select

from app.core.crypto import encrypt
from app.core.database import SessionLocal
from app.core.security import hash_password, password_policy_error
from app.core.timeutil import park_datetime, park_today
from app.models import (
    MapPoint,
    OperatingSchedule,
    PaymentChannel,
    Ride,
    RideSlot,
    SeedExclusion,
    TicketType,
    User,
    Wallet,
)
from app.services.gateways import demo
from app.services.park_map import DEFAULTS, NODES, place_ride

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
        140,
        5,
        24,
        30_000,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/0/00/Loop_and_launch_tube_close-up%2C_The_Incredible_Hulk_Coaster%2C_July_2006_-_ThrillZing.jpg/960px-Loop_and_launch_tube_close-up%2C_The_Incredible_Hulk_Coaster%2C_July_2006_-_ThrillZing.jpg",
    ),
    (
        "Đu quay Khổng lồ",
        "Ngắm toàn cảnh công viên từ độ cao 60m",
        "Vùng Trung tâm",
        None,
        15,
        40,
        0,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/4/46/Illuminated_Ferris_wheel_at_dusk_in_Vientiane%2C_Laos.jpg/960px-Illuminated_Ferris_wheel_at_dusk_in_Vientiane%2C_Laos.jpg",
    ),
    (
        "Thác nước Mạo hiểm",
        "Thuyền vượt thác cao 15m",
        "Vùng Nước",
        120,
        8,
        16,
        20_000,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f5/Walibi_World_-_Crazy_River_2.JPG/960px-Walibi_World_-_Crazy_River_2.JPG",
    ),
    (
        "Nhà ma Bí ẩn",
        "Hành trình trong ngôi nhà bị ám",
        "Vùng Bí ẩn",
        120,
        10,
        12,
        15_000,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e6/CMP_2113-1400x934.jpg/960px-CMP_2113-1400x934.jpg",
    ),
    (
        "Xe điện Đụng",
        "Lái xe điện đụng vui nhộn",
        "Vùng Gia đình",
        110,
        6,
        20,
        0,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f4/D%C3%BClmen%2C_Dreifaltigkeitskirmes_--_2018_--_2616.jpg/960px-D%C3%BClmen%2C_Dreifaltigkeitskirmes_--_2018_--_2616.jpg",
    ),
    (
        "Vòng quay Ngựa gỗ",
        "Vòng quay cổ điển cho cả gia đình",
        "Vùng Gia đình",
        None,
        5,
        30,
        0,
        "https://upload.wikimedia.org/wikipedia/commons/thumb/6/62/Night_time_merry-go-round_%2816973340648%29.jpg/960px-Night_time_merry-go-round_%2816973340648%29.jpg",
    ),
]


for name, duration, seats, price, description in [
    ("Tháp rơi tự do", 4, 16, 30000, "Ngắm toàn cảnh trước cú rơi từ đỉnh tháp."),
    ("Đĩa bay", 5, 20, 20000, "Chinh phục đường ray lượn sóng trên đĩa xoay."),
    ("Cầu trượt nước", 4, 12, 15000, "Trượt qua các khúc cua và đáp xuống hồ nước."),
    ("Thuyền vượt sóng", 8, 16, 25000, "Cùng đồng đội vượt ghềnh trên thuyền phao."),
    ("Tàu hỏa mini", 10, 30, 0, "Dạo một vòng khu vườn trên đoàn tàu tí hon."),
    ("Mê cung gương", 9, 18, 0, "Tìm đường thoát giữa những hình ảnh phản chiếu."),
    ("Rạp phim 5D", 12, 32, 15000, "Phiêu lưu cùng màn ảnh và ghế chuyển động."),
    ("Khinh khí cầu", 8, 16, 20000, "Bay qua quảng trường trên khinh khí cầu sắc màu."),
    (
        "Vòng xoay trên không",
        5,
        24,
        0,
        "Đu mình trên những chiếc ghế bay quanh trụ xoay.",
    ),
]:
    asset, node = DEFAULTS[name]
    RIDES.append(
        (
            name,
            description,
            NODES[node]["zone"],
            None,
            duration,
            seats,
            price,
            f"/app/park/img_ride_{asset}.jpg",
        )
    )


async def _ensure_user(
    db, email: str, name: str, role: str, env_key: str, station=None, rid=None
) -> None:
    if await db.get(SeedExclusion, email):
        return
    if (await db.execute(select(User).where(User.email == email))).scalar_one_or_none():
        return
    password = os.environ.get(env_key)
    if not password:
        print(f"  ! Bỏ qua {email}: thiếu biến môi trường {env_key}")
        return
    err = password_policy_error(password, email)
    if err:
        raise SystemExit(f"{env_key}: {err}")
    user = User(
        email=email,
        password_hash=await hash_password(password),
        full_name=name,
        role=role,
        assigned_station_type=station,
        assigned_ride_id=rid,
    )
    db.add(user)
    await db.flush()
    db.add(Wallet(user_id=user.id, balance=1_000_000 if role == "VISITOR" else 0))
    print(f"  + {role:7} {email}")


async def main() -> int:
    async with SessionLocal() as db:
        skip = set(await db.scalars(select(SeedExclusion.key)))
        print("Seeding users...")
        await _ensure_user(
            db, "admin@park.local", "Quản trị viên", "ADMIN", "SEED_ADMIN_PASSWORD"
        )
        await _ensure_user(
            db,
            "staff@park.local",
            "Nhân viên Cổng",
            "STAFF",
            "SEED_STAFF_PASSWORD",
            "GATE",
        )
        await _ensure_user(
            db,
            "visitor@park.local",
            "Nguyễn Văn Khách",
            "VISITOR",
            "SEED_VISITOR_PASSWORD",
        )

        for provider, label in [
            ("MOMO", "MoMo Sandbox"),
            ("VNPAY", "VNPay Sandbox"),
        ]:
            if not await db.scalar(
                select(PaymentChannel.id)
                .where(PaymentChannel.provider == provider)
                .limit(1)
            ):
                c = PaymentChannel(
                    provider=provider,
                    display_name=label,
                    is_active=demo() and provider != "BANK_VIETQR",
                    bank_bin="970422" if provider == "BANK_VIETQR" else None,
                )
                db.add(c)
                await db.flush()
                if demo():
                    c.config_encrypted = encrypt(
                        c, {"webhook_secret": secrets.token_hex(32)}
                    )
        print("Seeding ticket types...")
        for code, name, desc, price in TICKET_TYPES:
            if "type:" + code in skip:
                continue
            if not (
                await db.execute(select(TicketType).where(TicketType.code == code))
            ).scalar_one_or_none():
                db.add(
                    TicketType(
                        code=code,
                        name=name,
                        description=desc,
                        price=price,
                        fast_pass_quota=3 if code == "VIP" else 0,
                        min_height_cm={"ADULT": 140, "CHILD": 100}.get(code),
                        max_height_cm=139 if code == "CHILD" else None,
                    )
                )

        print("Seeding rides and slots...")
        today = park_today()
        for name, desc, zone, min_h, dur, cap, price, img_url in RIDES:
            if "ride:" + name in skip:
                continue
            ride = await db.scalar(select(Ride).where(Ride.seed_name == name))
            if ride is None:
                ride = await db.scalar(select(Ride).where(Ride.name == name))
                if ride and ride.seed_name:
                    continue
            if ride is None:
                ride = Ride(
                    seed_name=name,
                    name=name,
                    description=desc,
                    zone=zone,
                    min_height_cm=min_h,
                    duration_minutes=dur,
                    capacity_per_run=cap,
                    price=price,
                    image_url=img_url,
                    requires_booking=(name == "Rạp phim 5D"),
                )
                db.add(ride)
                await db.flush()
            elif ride.deleted_at:
                continue
            elif not ride.image_url or "picsum.photos" in ride.image_url:
                ride.image_url = img_url
            ride.seed_name = name
            asset, node = DEFAULTS[name]
            if ride.image_url == img_url or not ride.image_url:
                ride.image_url = f"/app/park/img_ride_{asset}.jpg"
            if not await db.scalar(
                select(MapPoint.node).where(MapPoint.ride_id == ride.id)
            ):
                await place_ride(db, ride, node)
                await db.flush()
            if not ride.requires_booking:
                continue
            for d in range(7):
                day = today + timedelta(days=d)
                if await db.get(OperatingSchedule, day):
                    continue
                existing = set(
                    (
                        await db.execute(
                            select(RideSlot.start_at).where(RideSlot.ride_id == ride.id)
                        )
                    ).scalars()
                )
                cur = park_datetime(day, time(8, 0))
                end = park_datetime(day, time(22, 0))
                while cur < end:
                    if (
                        f"slot:{ride.id}:{int(cur.timestamp())}" not in skip
                        and cur not in existing
                        and ride.capacity_per_run * ride.booking_quota_percent // 100
                    ):
                        db.add(
                            RideSlot(
                                ride_id=ride.id,
                                start_at=cur,
                                end_at=cur + timedelta(minutes=30),
                                capacity=ride.capacity_per_run
                                * ride.booking_quota_percent
                                // 100,
                            )
                        )
                    cur += timedelta(minutes=30)
        await db.commit()
    print("Seed completed.")
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
