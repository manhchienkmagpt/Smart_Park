from typing import Literal

from fastapi import APIRouter
from pydantic import BaseModel, Field
from sqlalchemy import select

from app.api.admin import CatalogAdmin
from app.api.deps import DB
from app.api.park import RideReader
from app.core.errors import AppError, not_found
from app.models import MapPoint, Ride
from app.services import ride_service
from app.services.audit import audit
from app.services.events import emit
from app.services.operations import coordinate
from app.services.park_map import DEFAULTS, EDGES, NODES

router = APIRouter(tags=["map"])


@router.get("/park/map")
async def park_map(_: RideReader, db: DB):
    rides = {r.id: r for r in await ride_service.list_rides(db)}
    assets = {
        rid: f"/app/park/img_ride_{DEFAULTS[name][0]}.jpg"
        for rid, name in await db.execute(select(Ride.id, Ride.seed_name))
        if name in DEFAULTS
    }
    points = []
    reserved = []
    for point in await db.scalars(select(MapPoint).order_by(MapPoint.node)):
        reserved.append(point.node)
        ride = rides.get(point.ride_id)
        if point.ride_id and not ride:
            continue
        points.append(
            {
                "node": point.node,
                "fallback": assets.get(point.ride_id),
                "kind": point.kind,
                "ride": ride,
                "name": ride.name if ride else point.name,
                "image_url": ride.image_url if ride else point.image_url,
            }
        )
    return {"nodes": NODES, "edges": EDGES, "points": points, "reserved": reserved}


class PointEdit(BaseModel):
    node: str = Field(max_length=12)
    name: str = Field(min_length=1, max_length=100)
    kind: Literal["ride", "gate", "ticket", "food", "wc", "medical", "parking", "atm"]
    image_url: str | None = Field(
        default=None, pattern=r"^(https://[^\s]{1,500}|/app/park/img_ride_[a-z]+\.jpg)$"
    )


async def save_point(db, admin, data, original=None):
    await coordinate(db, exclusive=True)
    if not data.name.strip():
        raise AppError(422, "MAP_NAME", "Hãy nhập tên điểm")
    if not NODES.get(data.node, {}).get("place"):
        raise AppError(422, "MAP_NODE", "Hãy chọn vị trí trên lối đi")
    point = await db.get(MapPoint, original) if original else None
    if original and not point:
        raise not_found("Điểm đã thay đổi, hãy tải lại bản đồ")
    if data.node != original and await db.get(MapPoint, data.node):
        raise AppError(409, "MAP_BUSY", "Vị trí đã được sử dụng")
    if point and point.ride_id:
        if data.kind != "ride":
            raise AppError(422, "MAP_KIND", "Chọn loại trò chơi")
        ride = await ride_service.get_ride(db, point.ride_id)
        ride.zone = NODES[data.node]["zone"]
        ride.image_url = data.image_url
        emit(db, "RIDE_STATUS_CHANGED", ride=ride.id)
    elif data.kind == "ride":
        raise AppError(422, "MAP_RIDE", "Thêm trò chơi trong danh mục trò chơi")
    if point is None:
        point = MapPoint()
        db.add(point)
    point.node, point.kind = data.node, data.kind
    if not point.ride_id:
        point.name, point.image_url = data.name.strip(), data.image_url
    audit(db, "MAP_SAVED", user_id=admin.id, node=data.node)
    emit(db, "MAP_UPDATED")
    await db.commit()
    return {"node": data.node}


@router.post("/admin/map")
async def add_point(data: PointEdit, admin: CatalogAdmin, db: DB):
    return await save_point(db, admin, data)


@router.put("/admin/map/{node}")
async def edit_point(node: str, data: PointEdit, admin: CatalogAdmin, db: DB):
    return await save_point(db, admin, data, node)


@router.delete("/admin/map/{node}", status_code=204)
async def remove_point(node: str, admin: CatalogAdmin, db: DB):
    await coordinate(db, exclusive=True)
    point = await db.get(MapPoint, node)
    if not point:
        raise not_found("Không tìm thấy điểm")
    if point.ride_id:
        raise AppError(
            409, "MAP_RIDE", "Xóa trò chơi qua danh mục để kiểm tra lượt đang hoạt động"
        )
    await db.delete(point)
    audit(db, "MAP_REMOVED", user_id=admin.id, node=node)
    emit(db, "MAP_UPDATED")
    await db.commit()
