#!/usr/bin/env python3
"""Draws the icons of the issues view: PNG files for 100 % and 200 % scale, for light and dark themes.

Needs only the standard library. Every icon is a list of shapes on a 16 x 16 grid; a shape is a function that
tells whether a point is inside it. Run from the root of the repository: python3 scripts/icons.py
"""
import math
import os
import struct
import zlib

TARGET = "bundles/ru.jimmo.edt.sonarq.ui/icons/issues"
SAMPLES = 8
HALO = 1.0
# These icons lie in the rows of the list.
IN_ROWS = ("blocking", "critical", "major", "other", "server", "check", "live", "unverified", "stale")


def rect(x0, y0, x1, y1, r=0.0):
    def inside(x, y):
        dx = max(x0 + r - x, 0, x - (x1 - r))
        dy = max(y0 + r - y, 0, y - (y1 - r))
        return x0 <= x <= x1 and y0 <= y <= y1 and dx * dx + dy * dy <= r * r + 1e-9
    return inside


def circle(cx, cy, r):
    return lambda x, y: (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def ring(cx, cy, r, w):
    return lambda x, y: (r - w) ** 2 <= (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def arc(cx, cy, r, w, start, end):
    """A part of a ring, angles in degrees clockwise from the right."""
    def inside(x, y):
        angle = math.degrees(math.atan2(y - cy, x - cx)) % 360
        return ring(cx, cy, r, w)(x, y) and start <= angle <= end
    return inside


def diamond(cx, cy, r):
    return lambda x, y: abs(x - cx) + abs(y - cy) <= r


def polygon(*points):
    def inside(x, y):
        result = False
        for (ax, ay), (bx, by) in zip(points, points[1:] + points[:1]):
            if (ay > y) != (by > y) and x < (bx - ax) * (y - ay) / (by - ay) + ax:
                result = not result
        return result
    return inside


def line(ax, ay, bx, by, w):
    def inside(x, y):
        length = (bx - ax) ** 2 + (by - ay) ** 2
        t = max(0, min(1, ((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / length))
        return (x - ax - t * (bx - ax)) ** 2 + (y - ay - t * (by - ay)) ** 2 <= (w / 2) ** 2
    return inside


def minus(shape, hole):
    return lambda x, y: shape(x, y) and not hole(x, y)


W = 1.5
# name: (colour in the light theme, colour in the dark theme, shapes)
GLYPH = ("#5a5f66", "#c4c8cd")
TEAL = ("#0b7f77", "#3fc7bc")
AMBER = ("#a66200", "#f0b04a")
ICONS = {
    "blocking": ("#a4161a", "#ff6b6e", [rect(3, 3, 13, 13, 1)]),
    "critical": ("#d9480f", "#ff8a4c", [diamond(8, 8, 6)]),
    "major": ("#b87a00", "#e8b339", [circle(8, 8, 5)]),
    "other": ("#6f7a86", "#a4aeb9", [ring(8, 8, 5, 1.7)]),
    "server": (*GLYPH, [minus(rect(2.5, 3, 13.5, 7.4, 1), rect(4, 4.5, 5.6, 5.9)),
                        minus(rect(2.5, 8.6, 13.5, 13, 1), rect(4, 10.1, 5.6, 11.5))]),
    # A computer screen with a tick: checked on this computer.
    "check": (*GLYPH, [minus(rect(1.8, 2.2, 14.2, 11.6, 1.2), rect(3.2, 3.6, 12.8, 10.2)),
                       line(5.4, 6.8, 7.2, 8.6, W), line(7.2, 8.6, 10.6, 5.2, W),
                       rect(7.1, 11, 8.9, 13), rect(4.8, 12.6, 11.2, 14, 0.5)]),
    "live": (*TEAL, [polygon((9.6, 1.5), (3.6, 9.2), (7.4, 9.2), (6.4, 14.5), (12.4, 6.8), (8.6, 6.8))]),
    "unverified": (*TEAL, [ring(8, 8, 6.2, 1.4), arc(8, 6.7, 2.4, W, 180, 360), arc(8, 6.7, 2.4, W, 0, 60),
                           line(8.4, 8.6, 8, 9.5, W), circle(8, 11.5, 0.95)]),
    "stale": (*AMBER, [ring(8, 8, 6.2, W), line(8, 4.6, 8, 8.3, W), line(8, 8.3, 10.6, 9.8, W)]),
    "refresh": (*GLYPH, [arc(8, 8, 5.6, W, 0, 300), polygon((9.2, 0.6), (14, 3.4), (9.6, 6.4))]),
    "cancel": (*GLYPH, [line(4.2, 4.2, 11.8, 11.8, 1.7), line(11.8, 4.2, 4.2, 11.8, 1.7)]),
    "settings": (*GLYPH, [line(2.5, y, 13.5, y, 1.4) for y in (4, 8, 12)]
                 + [circle(10.5, 4, 2), circle(5.5, 8, 2), circle(9, 12, 2)]),
    "group": (*GLYPH, [line(2.8, 3.5, 13.2, 3.5, W), line(6, 7, 13.2, 7, W), line(6, 10, 13.2, 10, W),
                       line(6, 13, 13.2, 13, W)]),
    "details": (*GLYPH, [minus(rect(1.8, 2.8, 14.2, 13.2, 1.4), rect(3.2, 4.2, 12.8, 11.8)),
                         rect(8.6, 3.5, 13.4, 12.5)]),
}


def png(path, size, color, shapes, halo):
    """Draws the shapes; a white halo keeps them visible on the background of a selected row."""
    rgb = bytes.fromhex(color[1:])
    around = [(HALO * math.cos(a * math.pi / 8), HALO * math.sin(a * math.pi / 8)) for a in range(16)]
    rows = b""
    for py in range(size):
        rows += b"\0"
        for px in range(size):
            hits = 0
            glow = 0
            for i in range(SAMPLES * SAMPLES):
                x = (px + (i % SAMPLES + 0.5) / SAMPLES) * 16 / size
                y = (py + (i // SAMPLES + 0.5) / SAMPLES) * 16 / size
                if any(shape(x, y) for shape in shapes):
                    hits += 1
                elif halo and any(shape(x + dx, y + dy) for shape in shapes for dx, dy in around):
                    glow += 1
            total = max(1, hits + glow)
            rows += bytes((c * hits + 255 * glow) // total for c in rgb) if hits + glow else rgb
            rows += bytes([round(255 * (hits + glow) / SAMPLES ** 2)])

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    with open(path, "wb") as file:
        file.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
                   + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def main():
    for theme, index in (("light", 0), ("dark", 1)):
        folder = os.path.join(TARGET, theme)
        os.makedirs(folder, exist_ok=True)
        for name, icon in ICONS.items():
            halo = theme == "light" and name in IN_ROWS
            png(os.path.join(folder, name + ".png"), 16, icon[index], icon[2], halo)
            png(os.path.join(folder, name + "@2x.png"), 32, icon[index], icon[2], halo)


if __name__ == "__main__":
    main()
