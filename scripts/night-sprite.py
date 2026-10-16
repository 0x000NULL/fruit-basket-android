"""Quantizes an anti-aliased 16 px favicon into the two pixel sprites the app shows, the way
Kumquat's pair look: every pixel exactly one palette colour at full alpha, or clear.

  day:   ink 181818, the fill F0E8D8, red D03828
  night: ink -> cream EDE6D6, red -> night seed E5483C, the fill clear

A pixel under half opacity is clear. A red-dominant one (red over the fill) is red when the red
share is at least half, else fill. Otherwise the ink share against the fill decides: at least half
is ink, else fill. Prints the grid so a broken outline is easy to see.

  python scripts/night-sprite.py <favicon-16.png> <day.png> <night.png>
"""
import sys
from PIL import Image

src, day_out, night_out = sys.argv[1], sys.argv[2], sys.argv[3]
INK = (24, 24, 24)
FILL_SRC = (244, 239, 227)
RED_SRC = (200, 50, 42)
DAY = {'ink': (24, 24, 24, 255), 'fill': (240, 232, 216, 255), 'red': (208, 56, 40, 255), 'clear': (0, 0, 0, 0)}
NIGHT = {'ink': (237, 230, 214, 255), 'fill': (0, 0, 0, 0), 'red': (229, 72, 60, 255), 'clear': (0, 0, 0, 0)}


def classify(r, g, b, a):
    if a < 128:
        return 'clear'
    if r - g > 40:
        s = (FILL_SRC[1] - g) / (FILL_SRC[1] - RED_SRC[1])
        return 'red' if s >= 0.5 else 'fill'
    lum = (r + g + b) / 3
    t = (sum(FILL_SRC) / 3 - lum) / (sum(FILL_SRC) / 3 - sum(INK) / 3)
    return 'ink' if t >= 0.5 else 'fill'


im = Image.open(src).convert('RGBA')
grid = [[classify(*im.getpixel((x, y))) for x in range(im.width)] for y in range(im.height)]

# A 1 px outline, as Kumquat's: keep only the ink that touches the fill or the red (8-way); the
# rest (Starfruit's favicon carries a thick drop shadow on its lower right) goes clear.
def touches_inside(x, y):
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            nx, ny = x + dx, y + dy
            if 0 <= ny < im.height and 0 <= nx < im.width and grid[ny][nx] in ('fill', 'red'):
                return True
    return False


grid = [['clear' if k == 'ink' and not touches_inside(x, y) else k for x, k in enumerate(row)] for y, row in enumerate(grid)]
for name, pal in ((day_out, DAY), (night_out, NIGHT)):
    out = Image.new('RGBA', im.size)
    for y, row in enumerate(grid):
        for x, k in enumerate(row):
            out.putpixel((x, y), pal[k])
    out.save(name, optimize=True)
for row in grid:
    print(''.join({'clear': '.', 'ink': '#', 'fill': 'o', 'red': 'R'}[k] for k in row))
