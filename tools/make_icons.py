"""生成 JebyTV 的 Launcher 图标与 Leanback banner（纯标准库，手写 PNG）。"""
import os
import struct
import zlib

ROOT = r"D:\rembyTV\app\src\main\res"
S = 4

BG_TOP = (24, 37, 58)
BG_BOTTOM = (11, 18, 32)
GOLD_L = (245, 200, 66)
GOLD_R = (240, 138, 36)
PLAY = (17, 24, 39)
BEZEL = (203, 213, 225)
STAND = (148, 163, 184)


def png(path, w, h, rows):
    raw = b"".join(b"\x00" + bytes(row) for row in rows)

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


def clamp01(v):
    return 0.0 if v < 0 else (1.0 if v > 1 else v)


def mix(c1, c2, t):
    return tuple(int(round(a + (b - a) * t)) for a, b in zip(c1, c2))


def rounded(nx, ny, x, y, w, h, r):
    if nx < x or ny < y or nx >= x + w or ny >= y + h:
        return False
    cx = min(max(nx, x + r), x + w - r)
    cy = min(max(ny, y + r), y + h - r)
    dx = nx - cx
    dy = ny - cy
    return dx * dx + dy * dy <= r * r


def triangle(nx, ny, a, b, c):
    def sign(p1, p2, p3):
        return (p1[0] - p3[0]) * (p2[1] - p3[1]) - (p2[0] - p3[0]) * (p1[1] - p3[1])

    p = (nx, ny)
    d1 = sign(p, a, b)
    d2 = sign(p, b, c)
    d3 = sign(p, c, a)
    has_neg = d1 < 0 or d2 < 0 or d3 < 0
    has_pos = d1 > 0 or d2 > 0 or d3 > 0
    return not (has_neg and has_pos)


def render(w, h, pixel):
    rw = w * S
    rh = h * S
    buf = bytearray(rw * rh * 4)
    for py in range(rh):
        ny = (py + 0.5) / rh
        for px in range(rw):
            nx = (px + 0.5) / rw
            r, g, b, a = pixel(nx, ny)
            i = (py * rw + px) * 4
            buf[i] = r * a // 255
            buf[i + 1] = g * a // 255
            buf[i + 2] = b * a // 255
            buf[i + 3] = a
    rows = []
    n = S * S
    for y in range(h):
        row = bytearray()
        for x in range(w):
            sr = sg = sb = sa = 0
            for dy in range(S):
                base = ((y * S + dy) * rw + x * S) * 4
                for dx in range(S):
                    i = base + dx * 4
                    sr += buf[i]
                    sg += buf[i + 1]
                    sb += buf[i + 2]
                    sa += buf[i + 3]
            a = sa // n
            if a:
                r = min(255, sr * 255 // sa)
                g = min(255, sg * 255 // sa)
                b = min(255, sb * 255 // sa)
            else:
                r = g = b = 0
            row += bytes((r, g, b, a))
        rows.append(row)
    return rows


def icon_pixel(nx, ny):
    if not rounded(nx, ny, 0, 0, 1, 1, 0.22):
        return (0, 0, 0, 0)
    color = mix(BG_TOP, BG_BOTTOM, clamp01(ny))
    dx = nx - 0.5
    dy = ny - 0.46
    dist = (dx * dx + dy * dy) ** 0.5
    if dist < 0.42:
        color = mix(color, GOLD_L, (1 - dist / 0.42) ** 2 * 0.12)
    if triangle(nx, ny, (0.425, 0.355), (0.425, 0.605), (0.645, 0.480)):
        return PLAY + (255,)
    if rounded(nx, ny, 0.175, 0.290, 0.65, 0.375, 0.035):
        return mix(GOLD_L, GOLD_R, clamp01((nx - 0.175) / 0.65)) + (255,)
    if rounded(nx, ny, 0.14, 0.255, 0.72, 0.445, 0.055):
        return BEZEL + (255,)
    if rounded(nx, ny, 0.475, 0.698, 0.05, 0.035, 0.010) or \
            rounded(nx, ny, 0.40, 0.727, 0.20, 0.030, 0.012):
        return STAND + (255,)
    return color + (255,)


def banner_pixel(nx, ny):
    color = mix((17, 24, 39), BG_BOTTOM, clamp01((nx + ny) / 2))
    dx = nx - 0.5
    dy = ny - 0.47
    dist = (dx * dx + dy * dy) ** 0.5
    if dist < 0.44:
        color = mix(color, GOLD_L, (1 - dist / 0.44) ** 2 * 0.16)
    if triangle(nx, ny, (0.445, 0.345), (0.445, 0.585), (0.575, 0.465)):
        return PLAY + (255,)
    if rounded(nx, ny, 0.30, 0.275, 0.40, 0.39, 0.040):
        return mix(GOLD_L, GOLD_R, clamp01((nx - 0.30) / 0.40)) + (255,)
    if rounded(nx, ny, 0.28, 0.24, 0.44, 0.45, 0.060):
        return BEZEL + (255,)
    if rounded(nx, ny, 0.485, 0.69, 0.03, 0.04, 0.010) or \
            rounded(nx, ny, 0.445, 0.725, 0.11, 0.025, 0.010):
        return STAND + (255,)
    return color + (255,)


ICON_SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

for folder, size in ICON_SIZES.items():
    png(os.path.join(ROOT, folder, "ic_launcher.png"), size, size, render(size, size, icon_pixel))

png(os.path.join(ROOT, "drawable-xhdpi", "ic_banner.png"), 320, 180, render(320, 180, banner_pixel))
