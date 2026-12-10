"""Derive every Android brand asset from the supplied MakeOut artwork.

The monogram is never redrawn: it is lifted from the supplied raster, its ink is
recovered as an alpha mask (un-blending the white background) and re-composited
at the sizes the platform needs. The wordmark is cropped from the supplied
lockup so the lettering stays the owner's artwork.
"""
import os

from PIL import Image

ICON = ".cloud-attachments/6a85b68e8c3d25907767b64f564ced8c17a9d11c568e36f14f181a565a18f1b6.webp"
SPLASH = ".cloud-attachments/a98a2b966f5b738bce63514f7a3eb1d13149ab1f90c1ceff53f4ddd635b7e1b0.webp"

RES = "app/src/main/res"
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}


def ink_layer(im, box):
    """Crop `box` and return RGBA where white becomes transparent."""
    region = im.crop(box).convert("RGB")
    w, h = region.size
    src = region.load()
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    dst = out.load()
    for y in range(h):
        for x in range(w):
            r, g, b = src[x, y]
            mn = min(r, g, b)
            raw = 255 - mn
            if raw <= 18:
                continue
            alpha = min(255, int((raw - 18) * 255 / (255 - 18)))
            t = alpha / 255.0
            # Un-blend from the white page: observed = true*t + 255*(1-t).
            def recover(c):
                v = (c - 255.0 * (1.0 - t)) / t
                return max(0, min(255, int(round(v))))

            dst[x, y] = (recover(r), recover(g), recover(b), alpha)
    return out


def alpha_bbox(im):
    box = im.getchannel("A").getbbox()
    return box if box else (0, 0, im.size[0], im.size[1])


def fitted(mark, canvas, width_fraction):
    """Center `mark` on a transparent square so its width is `width_fraction`."""
    mark = mark.crop(alpha_bbox(mark))
    target_w = max(1, int(canvas * width_fraction))
    scale = target_w / mark.size[0]
    target_h = max(1, int(round(mark.size[1] * scale)))
    resized = mark.resize((target_w, target_h), Image.LANCZOS)
    out = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    out.paste(resized, ((canvas - target_w) // 2, (canvas - target_h) // 2), resized)
    return out


def white_silhouette(mark):
    """Same geometry, pure white ink on transparent: OS tints it."""
    a = mark.getchannel("A")
    out = Image.new("RGBA", mark.size, (255, 255, 255, 0))
    out.putalpha(a)
    return out


icon = Image.open(ICON).convert("RGB")
# The artwork's soft drop shadow sits below y=910; the mark itself ends there.
mark = ink_layer(icon, (70, 255, 1180, 925))
mark = mark.crop(alpha_bbox(mark))
print("mark", mark.size)

# --- adaptive launcher foreground + monochrome ------------------------------
# 108dp layer. The mark is wide and short, so what matters is its bounding
# circle, not its width: at 50% the whole mark fits inside the 66dp safe
# circle every launcher mask guarantees, with margin for the squircle crop.
for name, mult in DENSITIES.items():
    px = int(round(108 * mult))
    fitted(mark, px, 0.50).save(f"{RES}/mipmap-{name}/ic_launcher_foreground.png", optimize=True)
    fitted(white_silhouette(mark), px, 0.50).save(
        f"{RES}/mipmap-{name}/ic_launcher_monochrome.png", optimize=True
    )

# --- notification small icon: 24dp, white, transparent ----------------------
for name, mult in DENSITIES.items():
    os.makedirs(f"{RES}/drawable-{name}", exist_ok=True)
    px = int(round(24 * mult))
    fitted(white_silhouette(mark), px, 0.86).save(
        f"{RES}/drawable-{name}/ic_stat_makeout.png", optimize=True
    )

# --- splash mark: sits inside the 192dp circle of the 288dp icon box -------
splash_mark = fitted(mark, 576, 0.45)
splash_mark.save(f"{RES}/drawable-nodpi/ic_splash_mark.png", optimize=True)

# --- wordmark, cropped from the supplied lockup ----------------------------
splash = Image.open(SPLASH).convert("RGB")
wordmark = ink_layer(splash, (130, 915, 625, 1015))
wordmark = wordmark.crop(alpha_bbox(wordmark))
print("wordmark", wordmark.size)
wordmark.save(f"{RES}/drawable-nodpi/logo_makeout_wordmark.png", optimize=True)

# In-app monogram for the custom splash transition (same geometry as the mark).
mark.resize((512, int(round(512 * mark.size[1] / mark.size[0]))), Image.LANCZOS).save(
    f"{RES}/drawable-nodpi/logo_makeout_mark.png", optimize=True
)
print("done")
