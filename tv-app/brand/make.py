#!/usr/bin/env python3
"""Draws the TV app's brand assets from one vector source: the Google TV banner (wordmark baked in), the adaptive
launcher icon (foreground + monochrome over a #131314 background), legacy PNG icons, the notification icon, the
in-app wordmark (assets/logo-wide.png) and the Play listing graphics (brand/store/).

    python3 tv-app/brand/make.py            # writes into tv-app/res, tv-app/assets and tv-app/brand/store
    python3 tv-app/brand/make.py --preview DIR   # also writes tv-banner.png, tv-icon.png, tv-row.png into DIR

Needs google-chrome (headless renders the SVG) and Pillow. The wordmark font, Source Serif 4 Bold (SIL OFL), is
fetched once into tv-app/build/fonts/, which git ignores; the PNGs carry it as pixels, so the app ships no font.
Specs: Google TV banner 320x180 px at xhdpi with the app name in the image, no badges; adaptive icon 108 dp with
the mark inside the 66 dp safe circle; 4K-ready banner and icon at xxxhdpi."""
import math, os, subprocess, sys, tempfile, urllib.request
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
RES = os.path.join(APP, "res")
BG = "#131314"          # the app's screens
CORAL = "#DE744A"       # the mark, as in the original logo
INK = "#ECEAE6"         # the wordmark
FONT_URL = ("https://fonts.gstatic.com/s/sourceserif4/v15/"
            "vEFy2_tTDB4M7-auWDN0ahZJW3IX2ih5nk3AucvUDf2OAVIJmeUDygwjivBtrhw.ttf")
FONT = os.path.join(APP, "build", "fonts", "SourceSerif4-Bold.ttf")

# ---- the mark: a coral spark with a little computer cut out of it, in a 100x100 box ----
# (angle in degrees from 12 o'clock, length from the centre): twelve rays, slightly uneven like a hand-cut spark.
RAYS = [(0, 48), (31, 44.5), (59, 47), (91, 44), (120, 47.5), (149, 44.5),
        (181, 47), (211, 44), (239, 47.5), (271, 44.5), (299, 47), (329, 44)]


def ray(angle, length):
    a = math.radians(angle - 90)
    ux, uy, px, py = math.cos(a), math.sin(a), -math.sin(a), math.cos(a)
    r0, w0, w1 = 16, 7.2, 4.9
    tip = length - w1
    pts = [(50 + ux * r0 + px * w0, 50 + uy * r0 + py * w0), (50 + ux * tip + px * w1, 50 + uy * tip + py * w1),
           (50 + ux * tip - px * w1, 50 + uy * tip - py * w1), (50 + ux * r0 - px * w0, 50 + uy * r0 - py * w0)]
    poly = '<polygon points="%s"/>' % " ".join("%.2f,%.2f" % p for p in pts)
    return poly + '<circle cx="%.2f" cy="%.2f" r="%.2f"/>' % (50 + ux * tip, 50 + uy * tip, w1)


def mark(color, uid):
    """The spark, with the computer (screen outline, two dots and a cursor, stand) cut out: it shows whatever is
    behind, so it reads right on the dark banner, the adaptive background and as a one-colour themed icon."""
    cut = ('<g stroke="#000" stroke-width="3.6" stroke-linecap="round" stroke-linejoin="round" fill="none">'
           '<rect x="33.5" y="36" width="33" height="23.5" rx="4.2"/>'
           '<line x1="51.5" y1="51.5" x2="59" y2="51.5" stroke-width="3.1"/>'
           '<line x1="50" y1="59.5" x2="50" y2="65.5"/><line x1="42.5" y1="66.5" x2="57.5" y2="66.5"/></g>'
           '<circle cx="40.6" cy="43.6" r="2" fill="#000"/><circle cx="46" cy="43.6" r="2" fill="#000"/>')
    shape = '<circle cx="50" cy="50" r="23"/>' + "".join(ray(a, l) for a, l in RAYS)
    return ('<defs><mask id="m%s" maskUnits="userSpaceOnUse" x="0" y="0" width="100" height="100">'
            '<rect width="100" height="100" fill="#fff"/>%s</mask></defs>'
            '<g fill="%s" mask="url(#m%s)">%s</g>') % (uid, cut, color, uid, shape)


def mark_svg(size, color=CORAL, x=0, y=0):
    return ('<svg x="%g" y="%g" width="%g" height="%g" viewBox="0 0 100 100" style="position:absolute;left:%gpx;'
            'top:%gpx;overflow:visible">%s</svg>') % (x, y, size, size, x, y, mark(color, "%d%d%d" % (size, x, y)))


def page(w, h, body, bg="transparent"):
    return ('<!doctype html><html><head><meta charset="utf-8"><style>@font-face{font-family:W;src:url("file://%s")}'
            'html,body{margin:0;width:%dpx;height:%dpx;overflow:hidden;background:%s}'
            '.wm{position:absolute;font-family:W;font-weight:700;color:%s;letter-spacing:-0.012em;white-space:nowrap}'
            '</style></head><body>%s</body></html>') % (FONT, w, h, bg, INK, body)


def render(html, w, h, out, scale=1):
    with tempfile.TemporaryDirectory() as d:
        src = os.path.join(d, "p.html")
        with open(src, "w") as f:
            f.write(html)
        png = os.path.join(d, "p.png")
        subprocess.run(["google-chrome", "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars",
                        "--default-background-color=00000000", "--force-device-scale-factor=%g" % scale,
                        "--window-size=%d,%d" % (w, h), "--screenshot=" + png, "file://" + src],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        im = Image.open(png).convert("RGBA")
        want = (round(w * scale), round(h * scale))
        if im.size != want:
            im = im.resize(want, Image.LANCZOS)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        im.save(out, optimize=True)
        return im


def lockup(mark_size, font, gap, left, top):
    """Spark + two-line wordmark, the same shape as the original logo."""
    lh = font * 0.98
    ty = top + (mark_size - 2 * lh) / 2 - font * 0.04
    return (mark_svg(mark_size, x=left, y=top) +
            '<div class="wm" style="left:%gpx;top:%gpx;font-size:%gpx;line-height:%gpx">Claude’s<br>Computer</div>'
            % (left + mark_size + gap, ty, font, lh))


def banner_html():
    # 320x180 dp-px canvas. Content (spark 88 + wordmark) sits well inside a 10% safe margin all round, so the
    # launcher's rounded corners, focus scale and any crop never touch it.
    return page(320, 180, lockup(88, 31.5, 13, 41, 46), BG)


def opaque(path):
    im = Image.open(path).convert("RGB")
    im.save(path, optimize=True)


def main():
    if not os.path.exists(FONT):
        os.makedirs(os.path.dirname(FONT), exist_ok=True)
        urllib.request.urlretrieve(FONT_URL, FONT)
    preview = sys.argv[sys.argv.index("--preview") + 1] if "--preview" in sys.argv else None

    # Banner: xhdpi is the spec (320x180); xxhdpi and xxxhdpi (640x360) keep it sharp on 4K launchers.
    for q, s in (("xhdpi", 1), ("xxhdpi", 1.5), ("xxxhdpi", 2)):
        p = os.path.join(RES, "drawable-" + q, "banner.png")
        render(banner_html(), 320, 180, p, s); opaque(p)
    # Play Console "TV banner" graphic: 1280x720.
    os.makedirs(os.path.join(HERE, "store"), exist_ok=True)
    p = os.path.join(HERE, "store", "tv-banner-1280x720.png"); render(banner_html(), 320, 180, p, 4); opaque(p)

    dens = (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4))
    # Adaptive icon foreground: 108 dp canvas, spark 60 dp across, centred: its tips stay inside the 66 dp safe
    # circle whatever mask the launcher uses.
    fg = page(108, 108, mark_svg(60, x=24, y=24))
    mono = page(108, 108, mark_svg(60, "#FFFFFF", x=24, y=24))
    for q, s in dens:
        render(fg, 108, 108, os.path.join(RES, "mipmap-" + q, "ic_launcher_foreground.png"), s)
        render(mono, 108, 108, os.path.join(RES, "mipmap-" + q, "ic_launcher_monochrome.png"), s)
    # Legacy icons (Android before 8): 48 dp, the spark on a dark rounded square / circle.
    sq = page(48, 48, '<div style="position:absolute;left:1px;top:1px;width:46px;height:46px;border-radius:10px;'
              'background:%s"></div>' % BG + mark_svg(38, x=5, y=5))
    rd = page(48, 48, '<div style="position:absolute;left:1px;top:1px;width:46px;height:46px;border-radius:50%%;'
              'background:%s"></div>' % BG + mark_svg(36, x=6, y=6))
    for q, s in dens:
        render(sq, 48, 48, os.path.join(RES, "mipmap-" + q, "ic_launcher.png"), s)
        render(rd, 48, 48, os.path.join(RES, "mipmap-" + q, "ic_launcher_round.png"), s)
    # Notification (status bar) icon: white on transparent, 24 dp.
    for q, s in dens:
        render(page(24, 24, mark_svg(23, "#FFFFFF", x=0.5, y=0.5)), 24, 24,
               os.path.join(RES, "drawable-" + q, "ic_notify.png"), s)
    # Play listing icon: 512x512, full square (Play rounds the corners itself).
    p = os.path.join(HERE, "store", "icon-512.png")
    render(page(108, 108, '<div style="position:absolute;inset:0;background:%s"></div>' % BG
                + mark_svg(76, x=16, y=16)), 108, 108, p, 512 / 108); opaque(p)
    # The in-app wordmark (status screens, curtain): transparent, 3x the old one for 4K screens.
    render(page(323, 120, lockup(120, 44, 16, 0, 0)), 323, 120, os.path.join(APP, "assets", "logo-wide.png"), 3)

    if preview:
        os.makedirs(preview, exist_ok=True)
        Image.open(os.path.join(RES, "drawable-xxxhdpi", "banner.png")).save(os.path.join(preview, "tv-banner.png"))
        icon_sheet(os.path.join(preview, "tv-icon.png"))
        render(row_html(), 1920, 1080, os.path.join(preview, "tv-row.png")); opaque(os.path.join(preview, "tv-row.png"))


def icon_sheet(out):
    """The adaptive icon under the masks launchers use (circle, squircle, rounded square), plus the legacy icon and
    the themed (monochrome) variant, on the app's dark background, with the 66 dp safe circle shown faintly."""
    fg = Image.open(os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_foreground.png"))
    mono = Image.open(os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_monochrome.png"))
    size = fg.size[0]  # 432 = 108 dp
    sheet = Image.new("RGBA", (6 * 360 + 7 * 40, 440), (32, 33, 36, 255))
    from PIL import ImageDraw
    def masked(layer, bg, shape):
        base = Image.new("RGBA", (size, size), bg); base.alpha_composite(layer)
        m = Image.new("L", (size, size), 0); d = ImageDraw.Draw(m); inset = size * 18 / 108
        box = (inset, inset, size - inset, size - inset)
        if shape == "circle": d.ellipse(box, fill=255)
        elif shape == "squircle": d.rounded_rectangle(box, radius=size * 0.42 * 72 / 108, fill=255)
        else: d.rounded_rectangle(box, radius=size * 0.12, fill=255)
        out = Image.new("RGBA", (size, size), (0, 0, 0, 0)); out.paste(base, (0, 0), m)
        return out.crop((int(inset), int(inset), int(size - inset), int(size - inset))).resize((320, 320), Image.LANCZOS)
    tiles = [masked(fg, (19, 19, 20, 255), "circle"), masked(fg, (19, 19, 20, 255), "squircle"),
             masked(fg, (19, 19, 20, 255), "square"),
             Image.open(os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher.png")).resize((320, 320), Image.LANCZOS),
             Image.open(os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_round.png")).resize((320, 320), Image.LANCZOS)]
    tint = Image.new("RGBA", mono.size, (215, 227, 255, 255)); tint.putalpha(mono.getchannel("A"))
    tiles.append(masked(tint, (40, 44, 60, 255), "circle"))
    for i, t in enumerate(tiles):
        sheet.alpha_composite(t, (40 + i * 400, 60))
    sheet.convert("RGB").save(out, optimize=True)


def row_html():
    """A mock of a Google TV home screen's apps row, our banner focused. Other tiles are plain placeholders."""
    banner = "file://" + os.path.join(RES, "drawable-xxxhdpi", "banner.png")
    tiles = [("#2d4a6b", "Photos"), ("#4b3a6e", "Music"), ("#2f5d4f", "Weather"), ("#6b3a3a", "Videos"),
             ("#5a5230", "Files"), ("#33415c", "Radio")]
    w, h, gap, x0, y0 = 300, 169, 30, 116, 590
    cards = ('<div style="position:absolute;left:%dpx;top:%dpx;width:%dpx;height:%dpx;border-radius:14px;'
             'overflow:hidden;transform:scale(1.1);transform-origin:left center;box-shadow:0 0 0 4px #f1f3f4,'
             '0 18px 40px rgba(0,0,0,.6)"><img src="%s" style="width:100%%;height:100%%;display:block"></div>'
             '<div style="position:absolute;left:%dpx;top:%dpx;font:500 26px Inter,sans-serif;color:#f1f3f4">'
             'Claude’s Computer</div>') % (x0, y0, w, h, banner, x0, y0 + h + 26)
    for i, (c, name) in enumerate(tiles):
        x = x0 + 30 + (i + 1) * (w + gap)
        cards += ('<div style="position:absolute;left:%dpx;top:%dpx;width:%dpx;height:%dpx;border-radius:14px;'
                  'background:%s;display:flex;align-items:center;justify-content:center;font:500 34px Inter,'
                  'sans-serif;color:rgba(255,255,255,.75)">%s</div>') % (x, y0, w, h, c, name)
    nav = "".join('<span style="margin-right:44px;%s">%s</span>' % (
        "color:#1f1f1f;background:#e8eaed;padding:10px 26px;border-radius:30px" if n == "Apps" else "", n)
        for n in ("For you", "Movies", "Shows", "Apps", "Library"))
    hero = ('<div style="position:absolute;left:116px;top:150px;width:1688px;height:330px;border-radius:24px;'
            'background:linear-gradient(100deg,#202124 0%,#26272b 55%,#2e2f33 100%)"></div>'
            '<div style="position:absolute;left:176px;top:240px;font:400 56px Inter,sans-serif;color:#e8eaed">'
            'Your apps</div><div style="position:absolute;left:176px;top:320px;font:400 28px Inter,sans-serif;'
            'color:#9aa0a6">Mock of a Google TV home row (preview, not a screenshot)</div>')
    body = ('<div style="position:absolute;left:116px;top:58px;font:500 26px Inter,sans-serif;color:#c4c7c5">%s</div>'
            '%s<div style="position:absolute;left:116px;top:530px;font:500 30px Inter,sans-serif;color:#e8eaed">'
            'Apps</div>%s') % (nav, hero, cards)
    return page(1920, 1080, body, "#111214")


if __name__ == "__main__":
    main()
