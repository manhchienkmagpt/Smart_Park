"""Walkable map geometry. All three clients draw these same junctions and paths."""

from sqlalchemy import select

from app.core.errors import AppError
from app.models import MapPoint

ZONES = ["Vùng Phiêu lưu", "Vùng Nước", "Vùng Gia đình", "Vùng Bí ẩn", "Vùng Trung tâm"]
# Two terraces on each side of the lake and a plaza by the entrance.
CENTRES = [(210, 148), (720, 148), (715, 412), (212, 410), (464, 600)]
NODES = {}
EDGES = []
for z, (x, y) in enumerate(CENTRES):
    hub = f"h{z}"
    NODES[hub] = {"x": x, "y": y, "zone": ZONES[z], "place": False}
    for k, (dx, dy) in enumerate(
        [
            (-112, -60),
            (0, -75),
            (112, -60),
            (-112, 53),
            (0, 67),
            (112, 53),
            (-150, 0),
            (150, 0),
        ]
    ):
        if z == 4 and k == 6:
            dx = -220
        if z == 1 and k == 5:
            dy = 92
        node = f"{z}-{k}"
        NODES[node] = {"x": x + dx, "y": y + dy, "zone": ZONES[z], "place": True}
        EDGES.append((hub, node))
EDGES += [
    ("0-2", "1-0"),
    ("1-4", "2-1"),
    ("2-3", "4-2"),
    ("4-0", "3-5"),
    ("3-1", "0-4"),
]

# Existing six are matched once by name. Asset and initial slot then stay independent of the label.
DEFAULTS = {
    "Tàu lượn Siêu tốc": ("rollercoaster", "0-0"),
    "Đu quay Khổng lồ": ("ferriswheel", "4-1"),
    "Thác nước Mạo hiểm": ("waterfall", "1-1"),
    "Nhà ma Bí ẩn": ("hauntedhouse", "3-0"),
    "Xe điện Đụng": ("bumpercar", "2-1"),
    "Vòng quay Ngựa gỗ": ("carousel", "2-0"),
    "Tháp rơi tự do": ("droptower", "0-1"),
    "Đĩa bay": ("disk", "0-2"),
    "Cầu trượt nước": ("slide", "1-2"),
    "Thuyền vượt sóng": ("rapids", "1-5"),
    "Tàu hỏa mini": ("train", "2-2"),
    "Mê cung gương": ("mirrors", "3-1"),
    "Rạp phim 5D": ("cinema", "3-2"),
    "Khinh khí cầu": ("balloon", "4-0"),
    "Vòng xoay trên không": ("swings", "4-2"),
}


async def place_ride(db, ride, preferred=None):
    occupied = set(await db.scalars(select(MapPoint.node)))
    candidates = [
        key for key, v in NODES.items() if v["place"] and v["zone"] == ride.zone
    ]
    if not candidates:
        return
    node = next(
        (
            key
            for key in [preferred, *candidates]
            if key in candidates and key not in occupied
        ),
        None,
    )
    if not node:
        raise AppError(409, "MAP_FULL", "Khu vực đã hết vị trí trống")
    db.add(MapPoint(node=node, ride_id=ride.id, kind="ride"))
