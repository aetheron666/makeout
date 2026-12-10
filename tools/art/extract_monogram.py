"""Extracts the MakeOut monogram from the supplied lockup as a tight, transparent PNG.

The source is the brand lockup on a white page. The monogram is isolated by
finding the first horizontal band of ink (the wordmark is the second band), so no
portion of the wordmark can leak into the mark. White-background removal is
un-premultiplied, so the black-to-magenta gradient survives.
"""
from PIL import Image
import sys

src, dst = sys.argv[1], sys.argv[2]
im = Image.open(src).convert("RGBA")
w, h = im.size
px = im.load()

# Alpha mask of every inked pixel (anything meaningfully darker than white).
def inked(x, y):
    r, g, b, a = px[x, y]
    return a > 8 and (255 - min(r, g, b)) > 6

rows = [any(inked(x, y) for x in range(0, w, 2)) for y in range(h)]
bands, start = [], None
for y, has in enumerate(rows):
    if has and start is None:
        start = y
    elif not has and start is not None:
        if y - start > 12:
            bands.append((start, y))
        start = None
if start is not None:
    bands.append((start, h))
if not bands:
    raise SystemExit("no ink found")

# The monogram is the first band; the wordmark is a later one.
y0, y1 = bands[0]
band = im.crop((0, y0, w, y1))
bw, bh = band.size
bpx = band.load()
out = Image.new("RGBA", band.size, (0, 0, 0, 0))
opx = out.load()
for y in range(bh):
    for x in range(bw):
        r, g, b, a = bpx[x, y]
        if a == 0:
            continue
        cov = 255 - min(r, g, b)
        if cov <= 2:
            continue
        alpha = cov
        opx[x, y] = (
            max(0, min(255, int(round((r - (255 - alpha)) * 255 / alpha)))),
            max(0, min(255, int(round((g - (255 - alpha)) * 255 / alpha)))),
            max(0, min(255, int(round((b - (255 - alpha)) * 255 / alpha)))),
            alpha,
        )

bbox = out.split()[3].point(lambda v: 255 if v > 6 else 0).getbbox()
mono = out.crop(bbox)

# Equal padding on a square canvas keeps the mark's proportions intact and
# leaves room so no glyph edge is ever clipped by a launcher mask.
side = int(max(mono.size) * 1.12)
canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
canvas.paste(mono, ((side - mono.size[0]) // 2, (side - mono.size[1]) // 2))
canvas = canvas.resize((720, 720), Image.LANCZOS)
canvas.save(dst, "PNG", optimize=True)
print("bands", bands[:3], "monogram", bbox, "->", dst, canvas.size)
