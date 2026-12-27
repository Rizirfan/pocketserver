"""Generate POCK brand assets from the guide geometry (viewBox 0 0 100 100,
outer ring r=32 stroke=14, gradient #2563EB -> #0A1A44, white mark).

Outputs:
  logo/pock-{agent,client,gallery,movie,drive}.svg    gradient tile + white mark
  logo/drive/*.png                                     Drive raster icon set
  docs/logo.svg                                        agent tile (docs header)
  web/public/favicon.svg                               client tile
  android/<app>/.../ic_launcher_foreground.xml         adaptive foreground (white mark)
  android/<app>/.../ic_launcher_background.xml         adaptive background (gradient)
  android/agent|client/.../ic_nas_*.xml                standalone tile vectors
  pocketgallery/assets/*.png                           Expo icons/splash/favicon
  desktop/build/icon.png|.ico                          Electron client icon

Run from the repo root:  python logo/generate_pock_assets.py
Internal identifiers are untouched: this only (re)draws icon artwork.
"""
from pathlib import Path
import math

ROOT = Path(__file__).resolve().parent.parent
BLUE = "#2563EB"
DEEP = "#0A1A44"
WHITE = "#FFFFFF"
BLACK = "#000000"
# Drive tile ring: frosted light-silver gradient (reference artwork).
SILVER_HI = "#FFFFFF"
SILVER_LO = "#C9D4E6"

# ---------------------------------------------------------------- SVG glyphs
RING = '<circle cx="50" cy="50" r="32" fill="none" stroke="{c}" stroke-width="14"/>'
GLYPHS = {
    "agent": '<path d="M50 34 C50 44, 56 50, 66 50 C56 50, 50 56, 50 66 C50 56, 44 50, 34 50 C44 50, 50 44, 50 34 Z" fill="{c}"/>',
    "client": (
        '<path d="M40 50 L58 40 M40 50 L58 60" stroke="{c}" stroke-width="4" stroke-linecap="round"/>'
        '<circle cx="40" cy="50" r="5" fill="{c}"/>'
        '<circle cx="58" cy="40" r="5" fill="{c}"/>'
        '<circle cx="58" cy="60" r="5" fill="{c}"/>'
    ),
    "gallery": '<circle cx="50" cy="50" r="14" fill="none" stroke="{c}" stroke-width="3" stroke-dasharray="10 4"/>',
    "movie": '<path d="M44 38 L64 50 L44 62 Z" fill="{c}" stroke="{c}" stroke-width="3" stroke-linejoin="round"/>',
    # Drive: open inbox tray (outer) with recessed cavity/notch + status dot
    # knocked out via even-odd fill, so the tile gradient shows through.
    "drive": (
        '<path fill-rule="evenodd" fill="{c}" d="'
        'M38 44H62Q64.5 44 65 46.5L66.8 53Q67 62 61 62.5H39Q33 62 33.2 53L35 46.5Q35.5 44 38 44Z '
        'M38.8 46.3H61.2Q62.8 46.3 63.2 48L64 52.5H57.5Q56 55.8 50 55.8Q44 55.8 42.5 52.5H36L36.8 48Q37.2 46.3 38.8 46.3Z '
        'M62.1 58.8a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0Z"/>'
    ),
}

# Drive tray geometry in guide coords (shared by SVG, VectorDrawable and PIL).
DRIVE_TRAY_OUTER = [(38, 44), (62, 44), (65, 46.5), (66.8, 53), (61, 62.5), (39, 62.5), (33.2, 53), (35, 46.5)]
DRIVE_TRAY_SLOT = [(38.8, 46.3), (61.2, 46.3), (63.2, 48), (64, 52.5), (57.5, 52.5), (54, 55.5),
                   (46, 55.5), (42.5, 52.5), (36, 52.5), (36.8, 48)]
DRIVE_DOT = (60.5, 58.8, 1.6)  # cx, cy, r


def tile_svg(variant: str) -> str:
    glyph = GLYPHS[variant].format(c=WHITE)
    # Drive reference: frosted silver ring + subtle bevel on the tile edge.
    silver_defs = ""
    ring_stroke = WHITE
    bevel = ""
    if variant == "drive":
        ring_stroke = "url(#silver)"
        bevel = ' stroke="#FFFFFF" stroke-opacity="0.22" stroke-width="1"'
        silver_defs = f'''
    <linearGradient id="silver" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="{SILVER_HI}"/>
      <stop offset="55%" stop-color="#E8EEF7"/>
      <stop offset="100%" stop-color="{SILVER_LO}"/>
    </linearGradient>'''
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" role="img" aria-label="POCK {variant}">
  <defs>
    <linearGradient id="g" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="{BLUE}"/>
      <stop offset="100%" stop-color="{DEEP}"/>
    </linearGradient>{silver_defs}
  </defs>
  <rect width="100" height="100" rx="22" fill="url(#g)"{bevel}/>
  <g transform="translate(14 14) scale(0.72)">
    {RING.format(c=ring_stroke)}
    {glyph}
  </g>
</svg>
'''


def mark_svg(variant: str, color: str = BLUE) -> str:
    glyph = GLYPHS[variant].format(c=color)
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" role="img" aria-label="POCK {variant} mark">
  {RING.format(c=color)}
  {glyph}
</svg>
'''


# ------------------------------------------------------- Android vector icons
def t(v: float) -> float:
    """Guide coords (0..100) -> adaptive-icon viewport (108), centered."""
    return 54 + (v - 50) * 0.95


def f(v: float) -> str:
    return f"{v:.1f}"


def circle_path(cx: float, cy: float, r: float) -> str:
    return (f"M{f(cx)},{f(cy - r)} A{f(r)},{f(r)} 0 1,1 {f(cx)},{f(cy + r)} "
            f"A{f(r)},{f(r)} 0 1,1 {f(cx)},{f(cy - r)} Z")


def glyph_vector(variant: str, color: str) -> str:
    if variant == "agent":
        # sparkle path, guide coords transformed
        def P(x, y):
            return f"{f(t(x))},{f(t(y))}"
        d = (f"M{P(50,34)} C{P(50,44)} {P(56,50)} {P(66,50)} "
             f"C{P(56,50)} {P(50,56)} {P(50,66)} "
             f"C{P(50,56)} {P(44,50)} {P(34,50)} "
             f"C{P(44,50)} {P(50,44)} {P(50,34)} Z")
        return f'<path android:fillColor="{color}" android:pathData="{d}"/>'
    if variant == "client":
        parts = [f'<path android:strokeColor="{color}" android:strokeWidth="3.8" '
                 f'android:strokeLineCap="round" android:fillColor="#00000000" '
                 f'android:pathData="M{f(t(40))},{f(t(50))} L{f(t(58))},{f(t(40))} '
                 f'M{f(t(40))},{f(t(50))} L{f(t(58))},{f(t(60))}"/>']
        for x, y in [(40, 50), (58, 40), (58, 60)]:
            parts.append(f'<path android:fillColor="{color}" '
                         f'android:pathData="{circle_path(t(x), t(y), 4.8)}"/>')
        return "\n    ".join(parts)
    if variant == "gallery":
        # 6 aperture arc segments (VectorDrawable has no strokeDashArray)
        segs = []
        r = 14 * 0.95
        for i in range(6):
            a0 = math.radians(-90 + i * 60 + 10)
            a1 = math.radians(-90 + i * 60 + 50)
            x0, y0 = 54 + r * math.cos(a0), 54 + r * math.sin(a0)
            x1, y1 = 54 + r * math.cos(a1), 54 + r * math.sin(a1)
            segs.append(f"M{f(x0)},{f(y0)} A{f(r)},{f(r)} 0 0,1 {f(x1)},{f(y1)}")
        return (f'<path android:strokeColor="{color}" android:strokeWidth="2.9" '
                f'android:strokeLineCap="round" android:fillColor="#00000000" '
                f'android:pathData="{" ".join(segs)}"/>')
    if variant == "drive":
        # Inbox tray: outer + slot + dot in one even-odd path (slot/dot are holes).
        def P(x, y):
            return f"{f(t(x))},{f(t(y))}"
        d = (
            f"M{P(38,44)} H{P(62,44).split(',')[0]} Q{P(64.5,44)} {P(65,46.5)} L{P(66.8,53)} "
            f"Q{P(67,62)} {P(61,62.5)} H{P(39,62.5).split(',')[0]} Q{P(33,62)} {P(33.2,53)} "
            f"L{P(35,46.5)} Q{P(35.5,44)} {P(38,44)} Z "
            f"M{P(38.8,46.3)} H{P(61.2,46.3).split(',')[0]} Q{P(62.8,46.3)} {P(63.2,48)} L{P(64,52.5)} "
            f"H{P(57.5,52.5).split(',')[0]} Q{P(56,55.8)} {P(50,55.8)} Q{P(44,55.8)} {P(42.5,52.5)} "
            f"H{P(36,52.5).split(',')[0]} L{P(36.8,48)} Q{P(37.2,46.3)} {P(38.8,46.3)} Z "
            f"{circle_path(t(60.5), t(58.8), 1.6 * 0.95)}"
        )
        return (f'<path android:fillColor="{color}" android:fillType="evenOdd" '
                f'android:pathData="{d}"/>')
    # movie
    d = f"M{f(t(44))},{f(t(38))} L{f(t(64))},{f(t(50))} L{f(t(44))},{f(t(62))} Z"
    return (f'<path android:fillColor="{color}" android:strokeColor="{color}" '
            f'android:strokeWidth="2.9" android:strokeLineJoin="round" android:pathData="{d}"/>')


def ring_vector(color: str) -> str:
    return (f'<path android:strokeColor="{color}" android:strokeWidth="13.3" '
            f'android:fillColor="#00000000" android:pathData="{circle_path(54, 54, 30.4)}"/>')


def foreground_xml(variant: str, tile: bool = False) -> str:
    inner = ""
    if tile:
        inner += f'''    <path android:pathData="M34,12 H74 C88,12 96,20 96,34 V74 C96,88 88,96 74,96 H34 C20,96 12,88 12,74 V34 C12,20 20,12 34,12 Z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="12" android:startY="12" android:endX="96" android:endY="96">
                <item android:offset="0.0" android:color="{BLUE}"/>
                <item android:offset="1.0" android:color="{DEEP}"/>
            </gradient>
        </aapt:attr>
    </path>
'''
    inner += f"    {ring_vector(WHITE)}\n    {glyph_vector(variant, WHITE)}"
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- POCK {variant} O-mark (logo/generate_pock_assets.py). Ring r=32/100 scaled into the 108dp adaptive viewport. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{inner}
</vector>
'''


BACKGROUND_XML = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- POCK brand gradient (#2563EB -> #0A1A44) for adaptive icons. -->
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <gradient
        android:startColor="{BLUE}"
        android:endColor="{DEEP}"
        android:angle="135" />
</shape>
'''


# ------------------------------------------------------------------ PNG icons
def _bezier(p0, p1, p2, p3, n=24):
    pts = []
    for i in range(n + 1):
        u = i / n
        mt = 1 - u
        x = mt**3 * p0[0] + 3 * mt * mt * u * p1[0] + 3 * mt * u * u * p2[0] + u**3 * p3[0]
        y = mt**3 * p0[1] + 3 * mt * mt * u * p1[1] + 3 * mt * u * u * p2[1] + u**3 * p3[1]
        pts.append((x, y))
    return pts


def _gradient(size):
    from PIL import Image
    small = 256
    img = Image.new("RGB", (small, small))
    px = img.load()
    c0 = tuple(int(BLUE[i:i + 2], 16) for i in (1, 3, 5))
    c1 = tuple(int(DEEP[i:i + 2], 16) for i in (1, 3, 5))
    for y in range(small):
        for x in range(small):
            u = (x + y) / (2 * (small - 1))
            px[x, y] = tuple(round(c0[i] + (c1[i] - c0[i]) * u) for i in range(3))
    return img.resize((size, size), Image.BILINEAR).convert("RGBA")


def draw_mark(draw, variant, size, color, box=None, img=None):
    """Draw the O mark. box = (cx, cy, mark_size) in px; default centered 72%."""
    from PIL import ImageDraw  # noqa: F401  (draw passed in)
    cx, cy, ms = box or (size / 2, size / 2, size * 0.72)
    u = ms / 100.0

    def P(x, y):
        return (cx + (x - 50) * u, cy + (y - 50) * u)

    ink = tuple(int(color[i:i + 2], 16) for i in (1, 3, 5)) + (255,)
    r = 32 * u
    # Drive (with canvas) draws its ring as a centered band in the mask below,
    # matching SVG; the generic PIL stroke grows inward from r=32 only.
    if variant != "drive" or img is None:
        draw.ellipse([cx - r, cy - r, cx + r, cy + r], outline=ink, width=max(1, round(14 * u)))
    if variant == "agent":
        pts = []
        pts += _bezier(P(50, 34), P(50, 44), P(56, 50), P(66, 50))
        pts += _bezier(P(66, 50), P(56, 50), P(50, 56), P(50, 66))
        pts += _bezier(P(50, 66), P(50, 56), P(44, 50), P(34, 50))
        pts += _bezier(P(34, 50), P(44, 50), P(50, 44), P(50, 34))
        draw.polygon(pts, fill=ink)
    elif variant == "client":
        w = max(1, round(4 * u))
        for a, b in [((40, 50), (58, 40)), ((40, 50), (58, 60))]:
            draw.line([P(*a), P(*b)], fill=ink, width=w)
        for node in [(40, 50), (58, 40), (58, 60)]:
            x, y = P(*node)
            rr = 5 * u
            draw.ellipse([x - rr, y - rr, x + rr, y + rr], fill=ink)
    elif variant == "gallery":
        r2 = 14 * u
        w = max(1, round(3 * u))
        for i in range(6):
            start = -90 + i * 60 + 10
            draw.arc([cx - r2, cy - r2, cx + r2, cy + r2], start=start, end=start + 40,
                     fill=ink, width=w)
    elif variant == "drive":
        # Tray with knocked-out slot + dot: build a mask, then paste the ink.
        from PIL import Image, ImageDraw as _ImageDraw
        outer = [P(x, y) for x, y in DRIVE_TRAY_OUTER]
        if img is None:
            draw.polygon(outer, fill=ink)
        else:
            mask = Image.new("L", img.size, 0)
            md = _ImageDraw.Draw(mask)
            ro, ri = 39 * u, 25 * u  # centered ring band (r32 stroke14), as in SVG
            md.ellipse([cx - ro, cy - ro, cx + ro, cy + ro], fill=255)
            md.ellipse([cx - ri, cy - ri, cx + ri, cy + ri], fill=0)
            md.polygon(outer, fill=255)
            md.polygon([P(x, y) for x, y in DRIVE_TRAY_SLOT], fill=0)
            dx, dy, dr = DRIVE_DOT
            x, y = P(dx, dy)
            rr = dr * u
            md.ellipse([x - rr, y - rr, x + rr, y + rr], fill=0)
            img.paste(Image.new("RGBA", img.size, ink), (0, 0), mask)
    elif variant == "movie":
        draw.polygon([P(44, 38), P(64, 50), P(44, 62)], fill=ink)


def tile_png(variant, size, rounded=False):
    from PIL import Image, ImageDraw
    S = size * 4  # supersample
    img = _gradient(S)
    if rounded:
        mask = Image.new("L", (S, S), 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, S, S], radius=S * 0.22, fill=255)
        img.putalpha(mask)
    draw_mark(ImageDraw.Draw(img), variant, S, WHITE, img=img)
    return img.resize((size, size), Image.LANCZOS)


def fg_png(variant, size, color=WHITE):
    from PIL import Image, ImageDraw
    S = size * 4
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    draw_mark(ImageDraw.Draw(img), variant, S, color, img=img)
    return img.resize((size, size), Image.LANCZOS)


def main():
    from PIL import Image
    logo = ROOT / "logo"
    for v in GLYPHS:
        (logo / f"pock-{v}.svg").write_text(tile_svg(v), encoding="utf-8")
        (logo / f"pock-{v}-mark.svg").write_text(mark_svg(v), encoding="utf-8")

    (ROOT / "docs/logo.svg").write_text(tile_svg("agent"), encoding="utf-8")
    (ROOT / "web/public").mkdir(parents=True, exist_ok=True)
    (ROOT / "web/public/favicon.svg").write_text(tile_svg("client"), encoding="utf-8")

    apps = {"agent": "agent", "client": "client", "movies": "movie"}
    for app, variant in apps.items():
        base = ROOT / "android" / app / "src/main/res/drawable"
        (base / "ic_launcher_foreground.xml").write_text(foreground_xml(variant), encoding="utf-8")
        (base / "ic_launcher_background.xml").write_text(BACKGROUND_XML, encoding="utf-8")
    # standalone in-app launcher-style vectors (same artwork incl. gradient tile)
    (ROOT / "android/agent/src/main/res/drawable/ic_nas_agent.xml").write_text(
        foreground_xml("agent", tile=True), encoding="utf-8")
    (ROOT / "android/client/src/main/res/drawable/ic_nas_user.xml").write_text(
        foreground_xml("client", tile=True), encoding="utf-8")

    pg = ROOT / "pocketgallery/assets"
    tile_png("gallery", 1024).save(pg / "icon.png")
    fg_png("gallery", 1024).save(pg / "android-icon-foreground.png")
    _gradient(1024).convert("RGBA").save(pg / "android-icon-background.png")
    fg_png("gallery", 1024, BLACK).save(pg / "android-icon-monochrome.png")
    # splash: gradient rounded tile centered on transparency (Expo contain over bg colour)
    splash = Image.new("RGBA", (4096, 4096), (0, 0, 0, 0))
    tile = tile_png("gallery", 1024, rounded=True).resize((2560, 2560), Image.LANCZOS)
    splash.alpha_composite(tile, ((4096 - 2560) // 2, (4096 - 2560) // 2))
    splash.resize((1024, 1024), Image.LANCZOS).save(pg / "splash-icon.png")
    tile_png("gallery", 512, rounded=True).save(pg / "favicon.png")

    desk = ROOT / "desktop/build"
    icon = tile_png("client", 1024, rounded=True)
    icon.save(desk / "icon.png")
    icon.save(desk / "icon.ico", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])

    # Pock Drive Expo assets (same recipe as Gallery above, drive variant)
    pd = ROOT / "pocketdrive/assets"
    if pd.exists():
        tile_png("drive", 1024).save(pd / "icon.png")
        fg_png("drive", 1024).save(pd / "android-icon-foreground.png")
        _gradient(1024).convert("RGBA").save(pd / "android-icon-background.png")
        fg_png("drive", 1024, BLACK).save(pd / "android-icon-monochrome.png")
        splash = Image.new("RGBA", (4096, 4096), (0, 0, 0, 0))
        tile = tile_png("drive", 1024, rounded=True).resize((2560, 2560), Image.LANCZOS)
        splash.alpha_composite(tile, ((4096 - 2560) // 2, (4096 - 2560) // 2))
        splash.resize((1024, 1024), Image.LANCZOS).save(pd / "splash-icon.png")
        tile_png("drive", 512, rounded=True).save(pd / "favicon.png")

    # Drive raster icon set (reference: logo/e85b6f4c-4db8-42b3-aa1d-acfeaec6d4e2.webp)
    drive_dir = ROOT / "logo" / "drive"
    drive_dir.mkdir(parents=True, exist_ok=True)
    tile_png("drive", 1024, rounded=True).save(drive_dir / "icon-1024.png")
    tile_png("drive", 512, rounded=True).save(drive_dir / "icon-512.png")
    tile_png("drive", 180).save(drive_dir / "apple-touch-icon.png")
    fg_png("drive", 1024).save(drive_dir / "android-icon-foreground.png")
    print("POCK assets generated.")


if __name__ == "__main__":
    main()
