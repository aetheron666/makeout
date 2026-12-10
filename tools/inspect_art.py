from PIL import Image

ICON = ".cloud-attachments/6a85b68e8c3d25907767b64f564ced8c17a9d11c568e36f14f181a565a18f1b6.webp"
SPLASH = ".cloud-attachments/a98a2b966f5b738bce63514f7a3eb1d13149ab1f90c1ceff53f4ddd635b7e1b0.webp"

for name in (ICON, SPLASH):
    im = Image.open(name).convert("RGB")
    print(name, im.size)
    w, h = im.size
    # find content bounds = pixels meaningfully darker/saturated than near-white
    px = im.load()
    minx, miny, maxx, maxy = w, h, -1, -1
    for y in range(h):
        for x in range(w):
            r, g, b = px[x, y]
            if min(r, g, b) < 210:
                if x < minx: minx = x
                if y < miny: miny = y
                if x > maxx: maxx = x
                if y > maxy: maxy = y
    print("  content bbox", (minx, miny, maxx, maxy))

    # row profile: how much ink per row, to split mark from wordmark
    rows = []
    for y in range(h):
        c = 0
        for x in range(w):
            r, g, b = px[x, y]
            if min(r, g, b) < 160:
                c += 1
        rows.append(c)
    gaps = []
    run = None
    for y, c in enumerate(rows):
        if c == 0:
            if run is None: run = y
        else:
            if run is not None and y - run > 8:
                gaps.append((run, y - 1))
            run = None
    if run is not None and h - run > 8:
        gaps.append((run, h - 1))
    print("  empty row bands:", gaps[:12])
