"""Generate POCK Drive, Gallery, and Agent (Server) icon assets from the user artwork
(logo/source-drive.webp, logo/source-gallery.webp, logo/source-server.webp).

Generates:
  - pocketdrive/assets/*.png + pocketdrive/android/app/src/main/res/ (mipmap-* & splash)
  - pocketgallery/assets/*.png + pocketgallery/android/app/src/main/res/ (mipmap-* & splash)
  - android/agent/src/main/res/ (mipmap-*, drawable adaptive XMLs, ic_nas_agent.xml)
  - logo/pock-{drive,gallery,agent}.svg, logo/pock-{drive,gallery,agent}-mark.svg, logo/drive/*.png
  - docs/logo.svg (frosted squircle + blue server rack)

Run from the repo root:
  python logo/generate_pock_assets.py
"""
from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
LOGO_DIR = ROOT / "logo"

# Frosted light-ice tile gradient matching uploaded artwork
TILE_TL = (255, 255, 255)
TILE_BR = (231, 235, 242)
TILE_BORDER = (212, 220, 232, 230)

# Android adaptive densities
ANDROID_DENSITIES = {
    "mdpi": (48, 108, 288),
    "hdpi": (72, 162, 432),
    "xhdpi": (96, 216, 576),
    "xxhdpi": (144, 324, 864),
    "xxxhdpi": (192, 432, 1152),
}


def make_frosted_gradient(size: int) -> Image.Image:
    """Smooth frosted off-white diagonal gradient matching the card background."""
    small = 256
    img = Image.new("RGB", (small, small))
    px = img.load()
    for y in range(small):
        for x in range(small):
            t = (x + y) / (2.0 * (small - 1))
            r = round(TILE_TL[0] + (TILE_BR[0] - TILE_TL[0]) * t)
            g = round(TILE_TL[1] + (TILE_BR[1] - TILE_TL[1]) * t)
            b = round(TILE_TL[2] + (TILE_BR[2] - TILE_TL[2]) * t)
            px[x, y] = (r, g, b)
    return img.resize((size, size), Image.BILINEAR).convert("RGBA")


def make_frosted_squircle(size: int, with_border: bool = True) -> Image.Image:
    """Rounded frosted squircle tile on transparent canvas."""
    S = size * 2
    grad = make_frosted_gradient(S)
    mask = Image.new("L", (S, S), 0)
    radius = round(S * 0.225)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=radius, fill=255)
    grad.putalpha(mask)
    if with_border:
        overlay = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        bw = max(2, round(S * 0.008))
        ImageDraw.Draw(overlay).rounded_rectangle(
            [bw // 2, bw // 2, S - 1 - bw // 2, S - 1 - bw // 2],
            radius=max(1, radius - bw // 2),
            outline=TILE_BORDER,
            width=bw,
        )
        grad = Image.alpha_composite(grad, overlay)
    return grad.resize((size, size), Image.LANCZOS)


def extract_clean_glyph(source_webp: Path) -> Image.Image:
    """Extract the blue metallic glyph onto a 512x512 transparent canvas,
    using matte color-unmixing against the known frosted card background.
    """
    src = Image.open(source_webp).convert("RGB")
    # Strict interior bounding box around the centered blue glyphs, completely clear
    # of the squircle card corners/drop-shadow (glyphs span x=362..661, y=316..605).
    x0, y0, x1, y1 = 336, 292, 688, 628
    crop = src.crop((x0, y0, x1, y1))
    w, h = crop.size
    in_px = crop.load()

    out = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    out_crop = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    out_px = out_crop.load()

    for y in range(h):
        for x in range(w):
            r, g, b = in_px[x, y]
            # Card coords inside [256..768, 204..716]
            cx = x0 + x - 256
            cy = y0 + y - 204
            t = (cx / 512.0 + cy / 512.0) * 0.5
            br = 255.0 - 22.0 * t
            bg = 255.0 - 19.0 * t
            bb = 255.0 - 13.0 * t

            sat = float(b - r)
            darkness = max(0.0, br - float(r))

            if sat <= 14.0 and darkness <= 24.0:
                continue

            alpha = max((sat - 13.0) / 28.0, (darkness - 24.0) / 36.0)
            if alpha <= 0.0:
                continue
            if alpha >= 1.0:
                out_px[x, y] = (r, g, b, 255)
            else:
                a_i = max(1, min(254, round(alpha * 255.0)))
                fr = max(0, min(255, round((r - (1.0 - alpha) * br) / alpha)))
                fg = max(0, min(255, round((g - (1.0 - alpha) * bg) / alpha)))
                fb = max(0, min(255, round((b - (1.0 - alpha) * bb) / alpha)))
                out_px[x, y] = (fr, fg, fb, a_i)

    # Center strictly inside 512x512 while preserving original 512px scale
    bbox = out_crop.getbbox()
    if bbox:
        gw = bbox[2] - bbox[0]
        gh = bbox[3] - bbox[1]
        glyph_tight = out_crop.crop(bbox)
        ox = (512 - gw) // 2
        oy = (512 - gh) // 2
        out.paste(glyph_tight, (ox, oy), glyph_tight)
    return out


def make_full_tile_icon(glyph_512: Image.Image, size: int, rounded: bool = False, glyph_boost: float = 1.06) -> Image.Image:
    """Frosted light gradient tile + centered extracted blue glyph."""
    tile = make_frosted_squircle(size) if rounded else make_frosted_gradient(size)
    g_size = round(size * glyph_boost)
    g_resized = glyph_512.resize((g_size, g_size), Image.LANCZOS)
    pos = ((size - g_size) // 2, (size - g_size) // 2)
    tile.alpha_composite(g_resized, pos)
    return tile


def make_round_icon(glyph_512: Image.Image, size: int, glyph_boost: float = 1.04) -> Image.Image:
    """Circular frosted light icon + centered glyph for legacy round mipmaps."""
    S = size * 2
    tile = make_frosted_gradient(S)
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, S - 1, S - 1], fill=255)
    tile.putalpha(mask)
    overlay = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    bw = max(2, round(S * 0.008))
    ImageDraw.Draw(overlay).ellipse([bw // 2, bw // 2, S - 1 - bw // 2, S - 1 - bw // 2], outline=TILE_BORDER, width=bw)
    tile = Image.alpha_composite(tile, overlay)

    g_size = round(S * glyph_boost)
    g_resized = glyph_512.resize((g_size, g_size), Image.LANCZOS)
    pos = ((S - g_size) // 2, (S - g_size) // 2)
    tile.alpha_composite(g_resized, pos)
    return tile.resize((size, size), Image.LANCZOS)


def make_adaptive_foreground(glyph_512: Image.Image, size: int, safe_scale: float = 0.72) -> Image.Image:
    """Adaptive foreground (108dp canvas; visible viewport is inner 66.7%).
    At safe_scale=0.72 of 1024, glyph (~58% of 512) spans ~42% of canvas (well inside 61% safe circle).
    """
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    g_size = round(size * safe_scale)
    g_resized = glyph_512.resize((g_size, g_size), Image.LANCZOS)
    pos = ((size - g_size) // 2, (size - g_size) // 2)
    canvas.alpha_composite(g_resized, pos)
    return canvas


def make_monochrome(fg: Image.Image) -> Image.Image:
    """Convert extracted RGBA foreground into a crisp pure-black monochrome stencil."""
    alpha = fg.split()[3]
    mono = Image.new("RGBA", fg.size, (0, 0, 0, 0))
    mono.paste((0, 0, 0, 255), (0, 0), alpha)
    return mono


def make_splash_icon(glyph_512: Image.Image, size: int) -> Image.Image:
    """Rounded frosted card centered on transparent canvas with soft elevation shadow."""
    S = max(1024, size * 2)
    canvas = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    card_sz = round(S * 0.66)
    cx = (S - card_sz) // 2
    cy = (S - card_sz) // 2

    # Soft shadow under squircle card
    shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    rad = round(card_sz * 0.225)
    ImageDraw.Draw(shadow).rounded_rectangle(
        [cx, cy + round(S * 0.015), cx + card_sz, cy + card_sz + round(S * 0.015)],
        radius=rad,
        fill=(15, 23, 42, 34),
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=round(S * 0.025)))
    canvas = Image.alpha_composite(canvas, shadow)

    card = make_full_tile_icon(glyph_512, card_sz, rounded=True, glyph_boost=1.06)
    canvas.alpha_composite(card, (cx, cy))
    return canvas.resize((size, size), Image.LANCZOS)


def write_expo_and_android_assets(app_dir: Path, glyph_512: Image.Image) -> None:
    assets_dir = app_dir / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)

    icon = make_full_tile_icon(glyph_512, 1024, rounded=False)
    icon.save(assets_dir / "icon.png")

    fg = make_adaptive_foreground(glyph_512, 1024, safe_scale=0.72)
    fg.save(assets_dir / "android-icon-foreground.png")

    bg = make_frosted_gradient(1024)
    bg.save(assets_dir / "android-icon-background.png")

    mono = make_monochrome(fg)
    mono.save(assets_dir / "android-icon-monochrome.png")

    splash_1024 = make_splash_icon(glyph_512, 1024)
    splash_1024.save(assets_dir / "splash-icon.png")

    fav = make_full_tile_icon(glyph_512, 512, rounded=True)
    fav.save(assets_dir / "favicon.png")

    res_dir = app_dir / "android/app/src/main/res"
    if not res_dir.exists():
        return

    for density, (ic_sz, ad_sz, sp_sz) in ANDROID_DENSITIES.items():
        mip = res_dir / f"mipmap-{density}"
        mip.mkdir(parents=True, exist_ok=True)
        make_full_tile_icon(glyph_512, ic_sz, rounded=True).save(mip / "ic_launcher.webp", "WEBP", quality=95, method=6)
        make_round_icon(glyph_512, ic_sz).save(mip / "ic_launcher_round.webp", "WEBP", quality=95, method=6)
        ad_fg = fg.resize((ad_sz, ad_sz), Image.LANCZOS)
        ad_bg = bg.resize((ad_sz, ad_sz), Image.LANCZOS)
        ad_mono = mono.resize((ad_sz, ad_sz), Image.LANCZOS)
        ad_fg.save(mip / "ic_launcher_foreground.webp", "WEBP", quality=95, method=6)
        ad_bg.save(mip / "ic_launcher_background.webp", "WEBP", quality=95, method=6)
        ad_mono.save(mip / "ic_launcher_monochrome.webp", "WEBP", quality=95, method=6)

        drw = res_dir / f"drawable-{density}"
        if drw.exists():
            make_splash_icon(glyph_512, sp_sz).save(drw / "splashscreen_logo.png")


def write_agent_android_mipmaps(glyph_512: Image.Image) -> None:
    res_dir = ROOT / "android/agent/src/main/res"
    fg = make_adaptive_foreground(glyph_512, 1024, safe_scale=0.72)
    bg = make_frosted_gradient(1024)
    mono = make_monochrome(fg)

    for density, (ic_sz, ad_sz, _) in ANDROID_DENSITIES.items():
        mip = res_dir / f"mipmap-{density}"
        mip.mkdir(parents=True, exist_ok=True)
        make_full_tile_icon(glyph_512, ic_sz, rounded=True).save(mip / "ic_launcher.webp", "WEBP", quality=95, method=6)
        make_round_icon(glyph_512, ic_sz).save(mip / "ic_launcher_round.webp", "WEBP", quality=95, method=6)
        fg.resize((ad_sz, ad_sz), Image.LANCZOS).save(mip / "ic_launcher_foreground.webp", "WEBP", quality=95, method=6)
        bg.resize((ad_sz, ad_sz), Image.LANCZOS).save(mip / "ic_launcher_background.webp", "WEBP", quality=95, method=6)
        mono.resize((ad_sz, ad_sz), Image.LANCZOS).save(mip / "ic_launcher_monochrome.webp", "WEBP", quality=95, method=6)


# ------------------------------------------------------- Crisp vector SVGs
SVG_CARD_DEFS = '''  <defs>
    <linearGradient id="tileBg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#FFFFFF"/>
      <stop offset="55%" stop-color="#F3F6FA"/>
      <stop offset="100%" stop-color="#E6ECF4"/>
    </linearGradient>
    <linearGradient id="glyphBlue" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#2563EB"/>
      <stop offset="55%" stop-color="#1741A8"/>
      <stop offset="100%" stop-color="#0A1D4D"/>
    </linearGradient>
    <linearGradient id="accentBlue" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#93C5FD"/>
      <stop offset="100%" stop-color="#60A5FA"/>
    </linearGradient>
  </defs>'''

SVG_GLYPHS = {
    "drive": '''  <!-- Drive inbox tray -->
  <path fill-rule="evenodd" fill="url(#glyphBlue)" d="M31.5 34.5H68.5Q72.2 34.5 73.6 38.0L79.2 51.8Q80.5 55.2 80.5 59.5V60.2Q80.5 67.5 73.0 67.5H27.0Q19.5 67.5 19.5 60.2V59.5Q19.5 55.2 20.8 51.8L26.4 38.0Q27.8 34.5 31.5 34.5Z M33.5 38.5H66.5Q68.8 38.5 69.8 40.8L74.5 52.8H60.8Q58.8 57.5 50.0 57.5Q41.2 57.5 39.2 52.8H25.5L30.2 40.8Q31.2 38.5 33.5 38.5Z M69.2 61.5a2.8 2.8 0 1 1-5.6 0a2.8 2.8 0 1 1 5.6 0Z"/>
  <path fill="url(#glyphBlue)" opacity="0.88" d="M32.8 39.2H67.2L73.0 52.2H60.5Q58.6 56.5 50.0 56.5Q41.4 56.5 39.5 52.2H27.0Z"/>''',
    "gallery": '''  <!-- 6-blade aperture shutter -->
  <g fill="url(#glyphBlue)">
    <path d="M51.8 22.2 A28 28 0 0 1 75.5 38.5 L53.2 38.5 Z"/>
    <path d="M76.5 41.2 A28 28 0 0 1 72.2 68.5 L61.0 49.2 L74.2 41.2 Z"/>
    <path d="M70.0 70.6 A28 28 0 0 1 46.8 77.8 L58.8 57.2 Z"/>
    <path d="M44.2 77.3 A28 28 0 0 1 24.5 61.5 L46.8 61.5 Z"/>
    <path d="M23.5 58.8 A28 28 0 0 1 27.8 31.5 L39.0 50.8 L25.8 58.8 Z"/>
    <path d="M30.0 29.4 A28 28 0 0 1 49.2 22.2 L41.2 42.8 Z"/>
  </g>''',
    "agent": '''  <!-- 3-tier server rack -->
  <g>
    <path fill="#1E54D6" d="M30.5 23.0H69.5Q72.2 23.0 73.6 25.4L78.0 34.2H22.0L26.4 25.4Q27.8 23.0 30.5 23.0Z"/>
    <rect x="22.0" y="36.2" width="56.0" height="12.2" rx="4.0" fill="url(#glyphBlue)"/>
    <rect x="22.0" y="50.6" width="56.0" height="12.2" rx="4.0" fill="url(#glyphBlue)"/>
    <rect x="22.0" y="65.0" width="56.0" height="12.2" rx="4.0" fill="url(#glyphBlue)"/>
    <!-- slanted vents + status bars & LEDs -->
    <g fill="#93C5FD" opacity="0.88">
      <path d="M27.0 45.2 L29.5 39.4 H31.6 L29.1 45.2 Z M31.2 45.2 L33.7 39.4 H35.8 L33.3 45.2 Z M35.4 45.2 L37.9 39.4 H40.0 L37.5 45.2 Z M39.6 45.2 L42.1 39.4 H44.2 L41.7 45.2 Z M43.8 45.2 L46.3 39.4 H48.4 L45.9 45.2 Z"/>
      <rect x="53.5" y="41.4" width="10.0" height="1.8" rx="0.9"/><circle cx="66.6" cy="42.3" r="1.4"/><circle cx="71.6" cy="42.3" r="1.9"/>
      <path d="M27.0 59.6 L29.5 53.8 H31.6 L29.1 59.6 Z M31.2 59.6 L33.7 53.8 H35.8 L33.3 59.6 Z M35.4 59.6 L37.9 53.8 H40.0 L37.5 59.6 Z M39.6 59.6 L42.1 53.8 H44.2 L41.7 59.6 Z M43.8 59.6 L46.3 53.8 H48.4 L45.9 59.6 Z"/>
      <rect x="53.5" y="55.8" width="10.0" height="1.8" rx="0.9"/><circle cx="66.6" cy="56.7" r="1.4"/><circle cx="71.6" cy="56.7" r="1.9"/>
      <path d="M27.0 74.0 L29.5 68.2 H31.6 L29.1 74.0 Z M31.2 74.0 L33.7 68.2 H35.8 L33.3 74.0 Z M35.4 74.0 L37.9 68.2 H40.0 L37.5 74.0 Z M39.6 74.0 L42.1 68.2 H44.2 L41.7 74.0 Z M43.8 74.0 L46.3 68.2 H48.4 L45.9 74.0 Z"/>
      <rect x="53.5" y="70.2" width="10.0" height="1.8" rx="0.9"/><circle cx="66.6" cy="71.1" r="1.4"/><circle cx="71.6" cy="71.1" r="1.9"/>
    </g>
  </g>''',
}


def make_tile_svg(variant: str) -> str:
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" role="img" aria-label="POCK {variant}">
{SVG_CARD_DEFS}
  <rect x="1" y="1" width="98" height="98" rx="22" fill="url(#tileBg)" stroke="#D4DCE8" stroke-width="1.5"/>
{SVG_GLYPHS[variant]}
</svg>
'''


def make_mark_svg(variant: str) -> str:
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" role="img" aria-label="POCK {variant} mark">
{SVG_CARD_DEFS}
{SVG_GLYPHS[variant]}
</svg>
'''


def main() -> None:
    drive_glyph = extract_clean_glyph(LOGO_DIR / "source-drive.webp")
    gallery_glyph = extract_clean_glyph(LOGO_DIR / "source-gallery.webp")
    server_glyph = extract_clean_glyph(LOGO_DIR / "source-server.webp")

    # 1. Expo & Android raster assets for Drive, Gallery, and Agent
    write_expo_and_android_assets(ROOT / "pocketdrive", drive_glyph)
    write_expo_and_android_assets(ROOT / "pocketgallery", gallery_glyph)
    write_agent_android_mipmaps(server_glyph)

    # 2. logo/ SVGs + Drive PNGs + docs/logo.svg
    for variant in ("drive", "gallery", "agent"):
        (LOGO_DIR / f"pock-{variant}.svg").write_text(make_tile_svg(variant), encoding="utf-8")
        (LOGO_DIR / f"pock-{variant}-mark.svg").write_text(make_mark_svg(variant), encoding="utf-8")

    (ROOT / "docs/logo.svg").write_text(make_tile_svg("agent"), encoding="utf-8")

    drive_dir = LOGO_DIR / "drive"
    drive_dir.mkdir(parents=True, exist_ok=True)
    make_full_tile_icon(drive_glyph, 1024, rounded=True).save(drive_dir / "icon-1024.png")
    make_full_tile_icon(drive_glyph, 512, rounded=True).save(drive_dir / "icon-512.png")
    make_full_tile_icon(drive_glyph, 180, rounded=False).save(drive_dir / "apple-touch-icon.png")
    make_adaptive_foreground(drive_glyph, 1024, safe_scale=0.72).save(drive_dir / "android-icon-foreground.png")

    print("Generated all Drive, Gallery, and Server/Agent icons successfully.")


if __name__ == "__main__":
    main()
