"""Create the local account workbook, then load the sample batch once into Smart Park."""

import json
import os
import random
import secrets
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / ".venv/map-tools"))
from openpyxl import Workbook, load_workbook
from openpyxl.styles import Font, PatternFill
from openpyxl.utils import get_column_letter

FILE = ROOT / ".venv/private/SmartPark-TaiKhoanMau.xlsx"
RIDES = [
    "Tàu lượn Siêu tốc",
    "Đu quay Khổng lồ",
    "Thác nước Mạo hiểm",
    "Nhà ma Bí ẩn",
    "Xe điện Đụng",
    "Vòng quay Ngựa gỗ",
    "Tháp rơi tự do",
    "Đĩa bay",
    "Cầu trượt nước",
    "Thuyền vượt sóng",
    "Tàu hỏa mini",
    "Mê cung gương",
    "Rạp phim 5D",
    "Khinh khí cầu",
    "Vòng xoay trên không",
]
HEAD = ["Mã tra cứu", "Họ tên", "Email", "Mật khẩu ban đầu", "Vai trò", "Chốt trực"]


def create():
    rng = random.Random(1984)
    wb = Workbook()
    wb.remove(wb.active)
    for staff, title, count in [(True, "Nhân viên", 20), (False, "Khách hàng", 500)]:
        sheet = wb.create_sheet(title)
        sheet.append(HEAD)
        for i in range(1, count + 1):
            code = f"NV{i:02}" if staff else f"KH{i:03}"
            surname = rng.choice(
                [
                    "Nguyễn",
                    "Lê",
                    "Lý",
                    "Phạm",
                    "Trần",
                    "Đặng",
                    "Hoàng",
                    "Võ",
                    "Đỗ",
                    "Bùi",
                    "Phan",
                    "Dương",
                ]
            )
            given = rng.choice(
                [
                    "Minh Anh",
                    "Thanh Tâm",
                    "Hoàng Nam",
                    "Ngọc Ánh",
                    "Thu Hà",
                    "Gia Huy",
                    "Minh Tú",
                    "Hải Yến",
                    "Đức Duy",
                    "Diệu Linh",
                    "Quốc Bảo",
                    "Bảo Trân",
                    "Khánh Vy",
                    "Tú Uyên",
                    "Trúc Mai",
                ]
            )
            station = (
                (RIDES[i - 1] if i <= 15 else "Cổng" if i <= 18 else "Quầy")
                if staff
                else ""
            )
            sheet.append(
                [
                    code,
                    f"{surname} {given}",
                    code.lower() + "@park.local",
                    "Sp!7" + secrets.token_urlsafe(14),
                    "STAFF" if staff else "VISITOR",
                    station,
                ]
            )
        sheet.freeze_panes = "B2"
        sheet.auto_filter.ref = sheet.dimensions
        for c in sheet[1]:
            c.font = Font(color="FFFFFF", bold=True)
            c.fill = PatternFill("solid", fgColor="155E55")
        for i, width in enumerate([15, 24, 27, 30, 15, 28], 1):
            sheet.column_dimensions[get_column_letter(i)].width = width
    FILE.parent.mkdir(parents=True, exist_ok=True)
    tmp = FILE.with_name(f".accounts-{secrets.token_hex(5)}.xlsx")
    try:
        wb.save(tmp)
        os.link(
            tmp, FILE
        )  # exclusive publication. Never replace a previously issued workbook.
    finally:
        tmp.unlink(missing_ok=True)


def main():
    if not FILE.exists():
        present = subprocess.check_output(
            [
                "docker",
                "compose",
                "exec",
                "-T",
                "db",
                "psql",
                "-U",
                "park",
                "-Atc",
                "select count(*) from users where sample_code is not null",
            ],
            cwd=ROOT,
        )
        if int(present.strip()):
            raise SystemExit("Đã có tài khoản mẫu. Hãy dùng lại Excel ban đầu.")
        create()
    wb = load_workbook(FILE, read_only=True)
    rows = [list(row) for sheet in wb for row in list(sheet.values)[1:]]
    if len(rows) != 520 or len({r[3] for r in rows}) != 520:
        raise ValueError("File Excel thiếu tài khoản hoặc trùng mật khẩu")
    subprocess.run(
        [
            "docker",
            "compose",
            "exec",
            "-T",
            "api",
            "python",
            "-m",
            "app.scripts.sample_history",
        ],
        input=json.dumps(rows).encode(),
        cwd=ROOT,
        check=True,
    )


if __name__ == "__main__":
    main()
