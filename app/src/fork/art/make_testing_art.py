"""Regenerates the Gooseflix (Testing) badged artwork in src/testing/res from goose.png and wordmark.png.

Produces unmistakable, high-contrast amber/orange TESTING branding on:
- Android TV leanback banners (320x180dp at xhdpi/xxhdpi/xxxhdpi + pre-API-26 xhdpi/ic_banner.png)
- Adaptive launcher icon foregrounds (108dp canvas, badge inside 66dp safe zone)
- Legacy square and round launcher icons (mdpi through xxxhdpi)
- Sign-in screen artwork (drawable-nodpi)

Usage (needs Pillow):
    python app/src/fork/art/make_testing_art.py app/src/testing/res
"""

import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

SRC = os.path.dirname(os.path.abspath(__file__))
RES = sys.argv[1] if len(sys.argv) > 1 else os.path.join(SRC, "..", "..", "testing", "res")

goose = Image.open(f"{SRC}/goose.png").convert("RGBA")
wordmark = Image.open(f"{SRC}/wordmark.png").convert("RGBA")

# Distinct dark warm charcoal-amber palette (clearly different from prod GooseFlix cool navy)
BG_DARK = (20, 14, 8)       # #140E08
BG_WARM = (48, 28, 10)      # #301C0A
GLOW = (245, 158, 11)       # #F59E0B (high-contrast amber)
AMBER = (245, 158, 11)      # #F59E0B
AMBER_DEEP = (217, 119, 6)  # #D97706
AMBER_LIGHT = (254, 243, 199)
INK = (17, 12, 6)           # near-black text on amber for maximum contrast

DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

FONT_CANDIDATES = [
    r"C:\Windows\Fonts\Roboto-Bold.ttf",
    r"C:\Windows\Fonts\Montserrat-Bold.ttf",
    r"C:\Windows\Fonts\arialbd.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
]


def load_bold_font(size):
    size = max(10, int(round(size)))
    for path in FONT_CANDIDATES:
        if os.path.exists(path):
            return ImageFont.truetype(path, size=size)
    return ImageFont.load_default()


def out(path):
    full = os.path.join(RES, path)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    return full


def fit_height(img, h):
    return img.resize((round(img.width * h / img.height), round(h)), Image.LANCZOS)


def fit_width(img, w):
    return img.resize((round(w), round(img.height * w / img.width)), Image.LANCZOS)


def backdrop(w, h, glow_at=(0.3, 0.5)):
    """Warm dark charcoal diagonal gradient with an amber glow."""
    grad = Image.new("RGB", (w, h))
    px = grad.load()
    for y in range(h):
        for x in range(w):
            t = min(1.0, (x / w + y / h) / 1.2)
            px[x, y] = tuple(round(BG_WARM[i] + (BG_DARK[i] - BG_WARM[i]) * t) for i in range(3))
    glow = Image.new("L", (w, h), 0)
    gx, gy = glow_at
    ImageDraw.Draw(glow).ellipse(
        [w * gx - w * 0.34, h * gy - h * 0.44, w * gx + w * 0.34, h * gy + h * 0.44],
        fill=95,
    )
    glow = glow.filter(ImageFilter.GaussianBlur(min(w, h) * 0.18))
    grad.paste(Image.new("RGB", (w, h), GLOW), (0, 0), glow)
    return grad.convert("RGBA")


def draw_centered_text(draw, box, text, font, fill):
    x0, y0, x1, y1 = box
    bbox = draw.textbbox((0, 0), text, font=font)
    tw = bbox[2] - bbox[0]
    th = bbox[3] - bbox[1]
    tx = x0 + (x1 - x0 - tw) / 2 - bbox[0]
    ty = y0 + (y1 - y0 - th) / 2 - bbox[1]
    draw.text((tx, ty), text, font=font, fill=fill)


# --- TV banner: 320x180 dp at xhdpi with amber border, corner ribbon, and bold TESTING strip ---
def banner(scale):
    S = 4  # draw 4x and downsample once for crisp edges
    w, h = 320 * scale * S // 2, 180 * scale * S // 2
    img = backdrop(w, h, glow_at=(0.24, 0.44))
    u = w / 320.0  # px per banner dp unit
    draw = ImageDraw.Draw(img)

    # High-contrast amber frame border
    border = round(4 * u)
    draw.rectangle(
        [border // 2, border // 2, w - 1 - border // 2, h - 1 - border // 2],
        outline=AMBER,
        width=border,
    )

    # Goose + wordmark positioned in upper-middle band to leave room for the bold TESTING strip
    margin, gap, goose_h = 12 * u, 6 * u, 80 * u
    g = fit_height(goose, goose_h)
    word_w = w - 2 * margin - g.width - gap - 4 * u
    t = fit_width(wordmark, word_w)
    center_y = h * 0.41
    x = margin
    img.alpha_composite(g, (round(x), round(center_y - g.height / 2)))
    x += g.width + gap
    img.alpha_composite(t, (round(x), round(center_y - t.height / 2 + 2 * u)))

    # Bold high-contrast bottom TESTING ribbon/pill across the lower band
    strip_h = 34 * u
    strip_margin_x = 18 * u
    strip_y0 = h - strip_h - 14 * u
    strip_y1 = strip_y0 + strip_h
    draw = ImageDraw.Draw(img)
    draw.rounded_rectangle(
        [strip_margin_x, strip_y0, w - strip_margin_x, strip_y1],
        radius=8 * u,
        fill=AMBER,
        outline=AMBER_LIGHT,
        width=max(2, round(1.8 * u)),
    )
    font = load_bold_font(21 * u)
    draw_centered_text(
        draw,
        (strip_margin_x, strip_y0, w - strip_margin_x, strip_y1),
        "TESTING",
        font,
        INK,
    )

    return img.resize((w // S, h // S), Image.LANCZOS).convert("RGB")


for name, scale in (("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
    banner(scale).save(out(f"mipmap-{name}/ic_banner_testing.png"), optimize=True)
# Pre-API-26 devices read mipmap-xhdpi/ic_banner.png directly
banner(2).save(out("mipmap-xhdpi/ic_banner.png"), optimize=True)


# --- Adaptive launcher icon foreground: 108dp canvas, art + TESTING badge inside 66dp safe zone ---
def adaptive_foreground(d):
    S = 4
    side = round(108 * d)
    big = side * S
    u = big / 108.0
    fg = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    # Subtle amber safe-zone ring + goose lifted slightly to make room for TESTING pill
    g = fit_height(goose, 40 * u)
    fg.alpha_composite(g, ((big - g.width) // 2, round(22 * u)))

    draw = ImageDraw.Draw(fg)
    # Bold TESTING pill inside the 66dp safe zone (x: 22..86, y: 63..82)
    bx0, by0, bx1, by1 = 22 * u, 63 * u, 86 * u, 82 * u
    draw.rounded_rectangle(
        [bx0, by0, bx1, by1],
        radius=5 * u,
        fill=AMBER,
        outline=AMBER_LIGHT,
        width=max(2, round(1.4 * u)),
    )
    font = load_bold_font(12.2 * u)
    draw_centered_text(draw, (bx0, by0, bx1, by1), "TESTING", font, INK)
    return fg.resize((side, side), Image.LANCZOS)


for name, d in DENSITIES.items():
    adaptive_foreground(d).save(out(f"mipmap-{name}/ic_launcher_foreground.webp"), lossless=True)


# --- Legacy launcher icons (pre-26 and launchers that ignore adaptive icons) ---
def legacy(side, round_shape):
    S = 4
    big = side * S
    u = big / 48.0
    bg = backdrop(big, big, glow_at=(0.45, 0.42))
    draw = ImageDraw.Draw(bg)

    # Goose upper-center
    g = fit_height(goose, 25 * u)
    bg.alpha_composite(g, ((big - g.width) // 2, round(4.5 * u)))

    # Bold high-contrast amber TESTING ribbon across bottom third
    draw = ImageDraw.Draw(bg)
    by0, by1 = 30.5 * u, 43.5 * u
    draw.rectangle([0, by0, big, by1], fill=AMBER)
    draw.line([(0, by0), (big, by0)], fill=AMBER_LIGHT, width=max(1, round(1.0 * u)))
    font = load_bold_font(8.4 * u)
    draw_centered_text(draw, (3 * u, by0, big - 3 * u, by1), "TESTING", font, INK)

    # Amber outer ring/border
    mask = Image.new("L", (big, big), 0)
    ring_w = max(2, round(1.8 * u))
    if round_shape:
        ImageDraw.Draw(mask).ellipse([0, 0, big - 1, big - 1], fill=255)
        draw.ellipse([ring_w // 2, ring_w // 2, big - 1 - ring_w // 2, big - 1 - ring_w // 2], outline=AMBER, width=ring_w)
    else:
        r = big * 0.22
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, big - 1, big - 1], radius=r, fill=255)
        draw.rounded_rectangle(
            [ring_w // 2, ring_w // 2, big - 1 - ring_w // 2, big - 1 - ring_w // 2],
            radius=r,
            outline=AMBER,
            width=ring_w,
        )

    icon = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    icon.paste(bg, (0, 0), mask)
    return icon.resize((side, side), Image.LANCZOS)


for name, d in DENSITIES.items():
    legacy(round(48 * d), False).save(out(f"mipmap-{name}/ic_launcher.webp"), lossless=True)
    legacy(round(48 * d), True).save(out(f"mipmap-{name}/ic_launcher_round.webp"), lossless=True)


# --- Sign-in screen artwork (nodpi) ---
fit_height(goose, 300).save(out("drawable-nodpi/sign_in_goose.png"), optimize=True)
fit_width(wordmark, 720).save(out("drawable-nodpi/sign_in_wordmark.png"), optimize=True)

print(f"Generated Gooseflix (Testing) artwork into {os.path.abspath(RES)}")
