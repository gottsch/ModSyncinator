"""Draws ModSyncinator's icon: a mod block inside two sync arrows, on the window's
green tile. The block echoes GottschCore's logo.

Writes ModSyncinator.ico (for the programs and installer) next to this script, and
icon-*.png (for the window) into the client's resources. Needs Pillow:
python make-icon.py
"""
import math
from pathlib import Path
from PIL import Image, ImageDraw

TILE = (0x5D, 0xCA, 0xA5, 255)
DARK = (0x04, 0x34, 0x2C, 255)
TOP = (0xEC, 0xFA, 0xF4, 255)
LEFT = (0x0F, 0x6E, 0x56, 255)
RIGHT = (0x08, 0x50, 0x41, 255)
HERE = Path(__file__).resolve().parent
WINDOW = HERE.parent / "src/main/resources/gottsch/modsyncinator/client/ui"
BIG = 1024


def cube(g, cx, cy, s):
    """An isometric block whose front edge ends at (cx, cy); s is half its width."""
    h = s * 0.58
    depth = s * 1.15
    top = [(cx, cy - 2 * h), (cx + s, cy - h), (cx, cy), (cx - s, cy - h)]
    g.polygon(top, fill=TOP)
    g.polygon([(cx - s, cy - h), (cx, cy), (cx, cy + depth), (cx - s, cy - h + depth)],
              fill=LEFT)
    g.polygon([(cx, cy), (cx + s, cy - h), (cx + s, cy - h + depth), (cx, cy + depth)],
              fill=RIGHT)


def arrow(g, cx, cy, radius, start, end, width):
    """A clockwise arc from start to end degrees, with its head at the end."""
    g.arc((cx - radius, cy - radius, cx + radius, cy + radius), start, end,
          fill=DARK, width=int(width))
    a = math.radians(end)
    px, py = cx + radius * math.cos(a), cy + radius * math.sin(a)
    tx, ty = -math.sin(a), math.cos(a)
    nx, ny = math.cos(a), math.sin(a)
    length, half = width * 1.9, width * 1.35
    g.polygon([(px + tx * length, py + ty * length), (px + nx * half, py + ny * half),
               (px - nx * half, py - ny * half)], fill=DARK)


def draw(size):
    # Drawn large and scaled down, so the edges are smooth at every size.
    image = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    g = ImageDraw.Draw(image)
    margin = BIG * 0.04
    g.rounded_rectangle((margin, margin, BIG - margin, BIG - margin),
                        radius=BIG * 0.22, fill=TILE)
    centre = BIG / 2
    arrow(g, centre, centre, BIG * 0.33, 200, 330, BIG * 0.055)
    arrow(g, centre, centre, BIG * 0.33, 20, 150, BIG * 0.055)
    cube(g, centre, centre + BIG * 0.02, BIG * 0.17)
    return image.resize((size, size), Image.LANCZOS)


sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
images = [draw(s) for s in sizes]
images[-1].save(HERE / "ModSyncinator.ico", sizes=[(s, s) for s in sizes],
                append_images=images[:-1])
for s in (16, 32, 48, 64, 128, 256):
    draw(s).save(WINDOW / f"icon-{s}.png")
print("Wrote", HERE / "ModSyncinator.ico")
