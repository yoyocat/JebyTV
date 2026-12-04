"""生成 App 图标 / Leanback banner（无 Pillow，直接手写 PNG）。"""
import os
import struct
import zlib

ROOT = r"D:\rembyTV\app\src\main\res"
BG = (30, 30, 30)
ACCENT = (255, 210, 74)


def png(path, w, h, rows):
    raw = b"".join(b"\x00" + bytes(r) for r in rows)

    def chunk(tag, data):
        return (struct.pack(">I", len(data)) + tag + data +
                struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    blob = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) +
            chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(blob)
    print("wrote", path, w, "x", h)


def in_round_rect(x, y, w, h, r):
    if x < 0 or y < 0 or x >= w or y >= h:
        return False
    cx = min(max(x, r), w - 1 - r)
    cy = min(max(y, r), h - 1 - r)
    dx = x - cx
    dy = y - cy
    return dx * dx + dy * dy <= r * r


def in_triangle(x, y, a, b, c):
    def sign(p1, p2, p3):
        return (p1[0] - p3[0]) * (p2[1] - p3[1]) - (p2[0] - p3[0]) * (p1[1] - p3[1])

    p = (x, y)
    d1 = sign(p, a, b)
    d2 = sign(p, b, c)
    d3 = sign(p, c, a)
    has_neg = d1 < 0 or d2 < 0 or d3 < 0
    has_pos = d1 > 0 or d2 > 0 or d3 > 0
    return not (has_neg and has_pos)


def icon(size, radius_ratio=0.22, tri_ratio=0.46):
    r = int(size * radius_ratio)
    cx = size / 2.0
    cy = size / 2.0
    s = size * tri_ratio
    a = (cx - s * 0.36, cy - s * 0.55)
    b = (cx - s * 0.36, cy + s * 0.55)
    c = (cx + s * 0.62, cy)
    rows = []
    for y in range(size):
        row = bytearray()
        for x in range(size):
            if not in_round_rect(x, y, size, size, r):
                row += bytes((0, 0, 0, 0))
            elif in_triangle(x, y, a, b, c):
                row += bytes(ACCENT + (255,))
            else:
                row += bytes(BG + (255,))
        rows.append(row)
    return rows


def banner(w, h):
    # 纯色底 + 居中播放三角
    cx = w / 2.0
    cy = h / 2.0
    s = h * 0.52
    a = (cx - s * 0.36, cy - s * 0.55)
    b = (cx - s * 0.36, cy + s * 0.55)
    c = (cx + s * 0.62, cy)
    rows = []
    for y in range(h):
        row = bytearray()
        for x in range(w):
            if in_triangle(x, y, a, b, c):
                row += bytes(ACCENT + (255,))
            else:
                row += bytes((20, 20, 20, 255))
        rows.append(row)
    return rows


png(os.path.join(ROOT, "mipmap-xhdpi", "ic_launcher.png"), 144, 144, icon(144))
png(os.path.join(ROOT, "mipmap-xxxhdpi", "ic_launcher.png"), 192, 192, icon(192))
png(os.path.join(ROOT, "drawable-xhdpi", "ic_banner.png"), 320, 180, banner(320, 180))
