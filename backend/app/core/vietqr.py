"""NAPAS 247 credit transfer to a bank account."""

import re
from binascii import crc_hqx

from app.core.errors import AppError

BANKS = {
    "970436": "Vietcombank",
    "970407": "Techcombank",
    "970422": "MB",
    "970418": "BIDV",
    "970416": "ACB",
    "970423": "TPBank",
    "970432": "VPBank",
    "970415": "VietinBank",
    "970403": "Sacombank",
    "970441": "VIB",
}


def field(tag, value):
    if len(value) > 99:
        raise ValueError("TLV too long")
    return f"{tag}{len(value):02d}{value}"


def vietqr(bank, account, amount, reference):
    if (
        bank not in BANKS
        or not re.fullmatch("[0-9]{5,24}", account or "")
        or not re.fullmatch("[A-Z0-9]{1,25}", reference)
    ):
        raise AppError(422, "INVALID_BANK", "Kiểm tra BIN, tài khoản và nội dung")
    beneficiary = field("00", bank) + field("01", account)
    merchant = field("00", "A000000727") + field("01", beneficiary) + field("02", "QRIBFTTA")
    payload = (
        "000201010212"
        + field("38", merchant)
        + "5303704"
        + field("54", str(amount))
        + "5802VN"
        + field("62", field("08", reference))
        + "6304"
    )
    return payload + f"{crc_hqx(payload.encode('ascii'), 0xFFFF):04X}"
