"""Zero-dependency ISO/IEC 18004 QR Code encoder for terminal display.

Supports Byte mode, ECC Level M, Versions 1..10 (up to 213 UTF-8 bytes),
rendered as scannable UTF-8 half-block characters for Windows Terminal / cmd.
"""

from __future__ import annotations

# (ec_per_block, g1_blocks, g1_data_cw, g2_blocks, g2_data_cw) for ECC Level M
_LEVEL_M_SPECS: dict[int, tuple[int, int, int, int, int]] = {
    1: (10, 1, 16, 0, 0),
    2: (16, 1, 28, 0, 0),
    3: (26, 1, 44, 0, 0),
    4: (18, 2, 32, 0, 0),
    5: (24, 2, 43, 0, 0),
    6: (16, 4, 27, 0, 0),
    7: (18, 4, 31, 0, 0),
    8: (22, 2, 38, 2, 39),
    9: (22, 3, 36, 2, 37),
    10: (26, 4, 43, 1, 44),
}

_ALIGNMENT_CENTERS: dict[int, tuple[int, ...]] = {
    1: (),
    2: (6, 18),
    3: (6, 22),
    4: (6, 26),
    5: (6, 30),
    6: (6, 34),
    7: (6, 22, 38),
    8: (6, 24, 42),
    9: (6, 26, 46),
    10: (6, 28, 50),
}

_GF_EXP = [0] * 512
_GF_LOG = [0] * 256
_x = 1
for _i in range(255):
    _GF_EXP[_i] = _x
    _GF_LOG[_x] = _i
    _x <<= 1
    if _x & 0x100:
        _x ^= 0x11D
for _i in range(255, 512):
    _GF_EXP[_i] = _GF_EXP[_i - 255]


def _gf_mul(a: int, b: int) -> int:
    if a == 0 or b == 0:
        return 0
    return _GF_EXP[_GF_LOG[a] + _GF_LOG[b]]


def _rs_generator(degree: int) -> list[int]:
    poly = [1]
    for i in range(degree):
        root = _GF_EXP[i]
        nxt = [0] * (len(poly) + 1)
        for j, coef in enumerate(poly):
            nxt[j] ^= coef
            nxt[j + 1] ^= _gf_mul(coef, root)
        poly = nxt
    return poly


def _rs_remainder(data: list[int], ec_count: int) -> list[int]:
    gen = _rs_generator(ec_count)
    rem = data + [0] * ec_count
    for i in range(len(data)):
        factor = rem[i]
        if factor != 0:
            for j in range(1, len(gen)):
                rem[i + j] ^= _gf_mul(gen[j], factor)
    return rem[len(data) :]


def _choose_version(payload_len: int) -> int:
    for ver in range(1, 11):
        _, g1_b, g1_d, g2_b, g2_d = _LEVEL_M_SPECS[ver]
        total_data_bits = (g1_b * g1_d + g2_b * g2_d) * 8
        cc_bits = 8 if ver <= 9 else 16
        if 4 + cc_bits + payload_len * 8 <= total_data_bits:
            return ver
    raise ValueError(f"QR payload too long ({payload_len} bytes; max 213)")


def _encode_codewords(payload: bytes, ver: int) -> list[int]:
    ec_len, g1_b, g1_d, g2_b, g2_d = _LEVEL_M_SPECS[ver]
    total_data_cw = g1_b * g1_d + g2_b * g2_d
    cc_bits = 8 if ver <= 9 else 16

    bits: list[int] = []

    def push(val: int, width: int) -> None:
        for shift in range(width - 1, -1, -1):
            bits.append((val >> shift) & 1)

    push(0b0100, 4)  # Byte mode
    push(len(payload), cc_bits)
    for b in payload:
        push(b, 8)

    cap_bits = total_data_cw * 8
    terminator = min(4, cap_bits - len(bits))
    push(0, terminator)
    while len(bits) % 8 != 0:
        bits.append(0)

    data_cw = [
        sum(bits[i + k] << (7 - k) for k in range(8))
        for i in range(0, len(bits), 8)
    ]
    pad_bytes = (0xEC, 0x11)
    idx = 0
    while len(data_cw) < total_data_cw:
        data_cw.append(pad_bytes[idx & 1])
        idx += 1

    blocks: list[list[int]] = []
    ec_blocks: list[list[int]] = []
    pos = 0
    for count, size in ((g1_b, g1_d), (g2_b, g2_d)):
        for _ in range(count):
            blk = data_cw[pos : pos + size]
            pos += size
            blocks.append(blk)
            ec_blocks.append(_rs_remainder(blk, ec_len))

    result: list[int] = []
    max_data = max(len(b) for b in blocks)
    for i in range(max_data):
        for blk in blocks:
            if i < len(blk):
                result.append(blk[i])
    for i in range(ec_len):
        for ec in ec_blocks:
            result.append(ec[i])
    return result


def _format_bits(mask: int) -> int:
    # Level M = 00
    data = (0b00 << 3) | mask
    rem = data << 10
    gen = 0b10100110111
    for shift in range(14, 9, -1):
        if rem & (1 << shift):
            rem ^= gen << (shift - 10)
    return ((data << 10) | rem) ^ 0b101010000010010


def _version_bits(ver: int) -> int:
    rem = ver << 12
    gen = 0b1111100100101
    for shift in range(17, 11, -1):
        if rem & (1 << shift):
            rem ^= gen << (shift - 12)
    return (ver << 12) | rem


def _mask_cond(mask: int, r: int, c: int) -> bool:
    if mask == 0:
        return (r + c) % 2 == 0
    if mask == 1:
        return r % 2 == 0
    if mask == 2:
        return c % 3 == 0
    if mask == 3:
        return (r + c) % 3 == 0
    if mask == 4:
        return ((r // 2) + (c // 3)) % 2 == 0
    if mask == 5:
        return ((r * c) % 2 + (r * c) % 3) == 0
    if mask == 6:
        return (((r * c) % 2 + (r * c) % 3) % 2) == 0
    return (((r + c) % 2 + (r * c) % 3) % 2) == 0


def _build_base_matrix(ver: int) -> tuple[list[list[bool]], list[list[bool]]]:
    n = 17 + 4 * ver
    modules = [[False] * n for _ in range(n)]
    is_func = [[False] * n for _ in range(n)]

    def set_fn(r: int, c: int, dark: bool) -> None:
        if 0 <= r < n and 0 <= c < n:
            modules[r][c] = dark
            is_func[r][c] = True

    def finder(top: int, left: int) -> None:
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = top + dr, left + dc
                if 0 <= r < n and 0 <= c < n:
                    in_outer = 0 <= dr <= 6 and 0 <= dc <= 6
                    on_border = dr in (0, 6) or dc in (0, 6)
                    in_center = 2 <= dr <= 4 and 2 <= dc <= 4
                    set_fn(r, c, in_outer and (on_border or in_center))

    finder(0, 0)
    finder(0, n - 7)
    finder(n - 7, 0)

    for i in range(8, n - 8):
        set_fn(6, i, i % 2 == 0)
        set_fn(i, 6, i % 2 == 0)

    centers = _ALIGNMENT_CENTERS[ver]
    for cr in centers:
        for cc in centers:
            # Skip only the 3 corners occupied by finder patterns
            if (cr <= 8 and cc <= 8) or (cr <= 8 and cc >= n - 9) or (cr >= n - 9 and cc <= 8):
                continue
            for dr in range(-2, 3):
                for dc in range(-2, 3):
                    dark = max(abs(dr), abs(dc)) != 1
                    set_fn(cr + dr, cc + dc, dark)

    # Dark module
    set_fn(n - 8, 8, True)

    # Reserve format areas
    for i in range(9):
        if i != 6:
            set_fn(8, i, False)
            set_fn(i, 8, False)
    for i in range(8):
        set_fn(8, n - 1 - i, False)
        set_fn(n - 1 - i, 8, False)
    # Restore dark module overwritten by loop above
    set_fn(n - 8, 8, True)

    # Version info for v >= 7
    if ver >= 7:
        vbits = _version_bits(ver)
        for i in range(18):
            bit = bool((vbits >> i) & 1)
            r = i // 3
            c = n - 11 + (i % 3)
            set_fn(r, c, bit)
            set_fn(c, r, bit)

    return modules, is_func


def _apply_format(modules: list[list[bool]], mask: int) -> None:
    n = len(modules)
    fb = _format_bits(mask)
    # Bit 0 is LSB, bit 14 is MSB
    # Around top-left finder:
    coords_a = [
        (8, 0),
        (8, 1),
        (8, 2),
        (8, 3),
        (8, 4),
        (8, 5),
        (8, 7),
        (8, 8),
        (7, 8),
        (5, 8),
        (4, 8),
        (3, 8),
        (2, 8),
        (1, 8),
        (0, 8),
    ]
    # Split across bottom-left and top-right:
    coords_b = [
        (n - 1, 8),
        (n - 2, 8),
        (n - 3, 8),
        (n - 4, 8),
        (n - 5, 8),
        (n - 6, 8),
        (n - 7, 8),
        (8, n - 8),
        (8, n - 7),
        (8, n - 6),
        (8, n - 5),
        (8, n - 4),
        (8, n - 3),
        (8, n - 2),
        (8, n - 1),
    ]
    for i in range(15):
        bit = bool((fb >> (14 - i)) & 1)
        ra, ca = coords_a[i]
        rb, cb = coords_b[i]
        modules[ra][ca] = bit
        modules[rb][cb] = bit


def _penalty(modules: list[list[bool]]) -> int:
    n = len(modules)
    score = 0

    def run_score(seq: list[bool]) -> int:
        s = 0
        run_val = seq[0]
        run_len = 1
        for val in seq[1:]:
            if val == run_val:
                run_len += 1
            else:
                if run_len >= 5:
                    s += 3 + (run_len - 5)
                run_val = val
                run_len = 1
        if run_len >= 5:
            s += 3 + (run_len - 5)
        return s

    for r in range(n):
        score += run_score(modules[r])
    for c in range(n):
        score += run_score([modules[r][c] for r in range(n)])

    for r in range(n - 1):
        for c in range(n - 1):
            v = modules[r][c]
            if v == modules[r][c + 1] == modules[r + 1][c] == modules[r + 1][c + 1]:
                score += 3

    pat1 = [True, False, True, True, True, False, True, False, False, False, False]
    pat2 = [False, False, False, False, True, False, True, True, True, False, True]
    for r in range(n):
        row = modules[r]
        for c in range(n - 10):
            seg = row[c : c + 11]
            if seg == pat1 or seg == pat2:
                score += 40
    for c in range(n):
        col = [modules[r][c] for r in range(n)]
        for r in range(n - 10):
            seg = col[r : r + 11]
            if seg == pat1 or seg == pat2:
                score += 40

    dark = sum(1 for row in modules for cell in row if cell)
    pct = (dark * 100) / (n * n)
    score += int(abs(pct - 50) // 5) * 10
    return score


def encode_qr(text: str) -> list[list[bool]]:
    """Encode UTF-8 text into a boolean QR matrix (True = dark module)."""
    payload = text.encode("utf-8")
    ver = _choose_version(len(payload))
    codewords = _encode_codewords(payload, ver)
    base, is_func = _build_base_matrix(ver)
    n = len(base)

    # Place data bits in zigzag order
    bit_idx = 0
    total_bits = len(codewords) * 8
    upward = True
    col = n - 1
    while col > 0:
        if col == 6:
            col -= 1
        rows = range(n - 1, -1, -1) if upward else range(n)
        for row in rows:
            for dc in (0, -1):
                c = col + dc
                if not is_func[row][c]:
                    bit = False
                    if bit_idx < total_bits:
                        cw = codewords[bit_idx >> 3]
                        bit = bool((cw >> (7 - (bit_idx & 7))) & 1)
                        bit_idx += 1
                    base[row][c] = bit
        upward = not upward
        col -= 2

    best_score = None
    best_matrix: list[list[bool]] | None = None
    for mask in range(8):
        cand = [row[:] for row in base]
        for r in range(n):
            for c in range(n):
                if not is_func[r][c] and _mask_cond(mask, r, c):
                    cand[r][c] = not cand[r][c]
        _apply_format(cand, mask)
        sc = _penalty(cand)
        if best_score is None or sc < best_score:
            best_score = sc
            best_matrix = cand
    assert best_matrix is not None
    return best_matrix


def render_terminal_qr(text: str, border: int = 2, invert: bool = True) -> str:
    """Render QR code using UTF-8 half-block characters.

    invert=True assumes a dark terminal background (renders light quiet zone
    using foreground blocks, dark modules as terminal background — standard for
    Windows Terminal / PowerShell / cmd).
    """
    matrix = encode_qr(text)
    n = len(matrix)
    size = n + 2 * border
    padded = [[False] * size for _ in range(size)]
    for r in range(n):
        for c in range(n):
            padded[r + border][c + border] = matrix[r][c]

    lines: list[str] = []
    for r in range(0, size, 2):
        row_chars: list[str] = []
        for c in range(size):
            top_dark = padded[r][c]
            bot_dark = padded[r + 1][c] if r + 1 < size else False
            if invert:
                # White (light) module = lit pixel on dark terminal
                top_lit = not top_dark
                bot_lit = not bot_dark
            else:
                top_lit = top_dark
                bot_lit = bot_dark
            if top_lit and bot_lit:
                row_chars.append("█")
            elif top_lit:
                row_chars.append("▀")
            elif bot_lit:
                row_chars.append("▄")
            else:
                row_chars.append(" ")
        lines.append("".join(row_chars))
    return "\n".join(lines)
