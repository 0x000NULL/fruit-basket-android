"""Derives a night sprite from an anti-aliased day favicon, the way the other fruits' night
sprites relate to their day ones (Kumquat: ink 181818 -> cream EDE6D6, red D03828 -> night seed
E5483C, the cream fill -> transparent). Each pixel is split into its ink and red share against
the cream fill; the share becomes the night colour's alpha."""
import sys
from PIL import Image

src, dst = sys.argv[1], sys.argv[2]
INK = (24, 24, 24)
CREAM = (244, 239, 227)
RED = (200, 50, 42)
NIGHT_INK = (237, 230, 214)   # Kumquat's night outline
NIGHT_RED = (229, 72, 60)     # seed, night

im = Image.open(src).convert('RGBA')
out = Image.new('RGBA', im.size, (0, 0, 0, 0))
for y in range(im.height):
    for x in range(im.width):
        r, g, b, a = im.getpixel((x, y))
        if a == 0:
            continue
        if r - g > 40:
            # red over cream: the red share from the green channel
            s = (CREAM[1] - g) / (CREAM[1] - RED[1])
            s = max(0.0, min(1.0, s))
            out.putpixel((x, y), NIGHT_RED + (round(a * s),))
        else:
            # ink over cream (or over nothing at the edge): the ink share from luminance
            lum = (r + g + b) / 3
            t = (sum(CREAM) / 3 - lum) / (sum(CREAM) / 3 - sum(INK) / 3)
            t = max(0.0, min(1.0, t))
            out.putpixel((x, y), NIGHT_INK + (round(a * t),))
out.save(dst, optimize=True)
out.resize((256, 256), Image.NEAREST).save(dst.replace('.png', '-x16.png'))
print(dst)
