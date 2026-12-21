#!/usr/bin/env python3
"""Generates the bundled One-UI-inspired fluid wallpapers.

Run from the repo root:  python3 tools/generate_wallpapers.py
Outputs WebP assets into app/src/main/assets/wallpapers/.
"""
from __future__ import annotations

import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / "app" / "src" / "main" / "assets" / "wallpapers"
W, H = 1080, 2340
RW, RH = 540, 1170  # working resolution (half of output)


def hex_rgb(h: str):
    h = h.lstrip("#")
    return np.array([int(h[i : i + 2], 16) for i in (0, 2, 4)], dtype=np.float32)


def rgb(h: str):
    return tuple(int(c) for c in hex_rgb(h))


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0 + 1e-6), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def base_gradient(w, h, stops, angle=70.0):
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    x = xx / w
    y = yy / w
    a = math.radians(angle)
    v = x * math.cos(a) + y * math.sin(a)
    v = (v - v.min()) / (v.max() - v.min() + 1e-6)
    out = np.zeros((h, w, 3), dtype=np.float32)
    cols = [hex_rgb(c) for _, c in stops]
    pos = [p for p, _ in stops]
    for i in range(len(stops) - 1):
        t = np.clip((v - pos[i]) / (pos[i + 1] - pos[i] + 1e-6), 0, 1)
        t = t * t * (3 - 2 * t)
        seg = cols[i] + (cols[i + 1] - cols[i]) * t[..., None]
        out = np.where(((v >= pos[i]) & (v <= pos[i + 1]))[..., None], seg, out)
    out[v < pos[0]] = cols[0]
    out[v > pos[-1]] = cols[-1]
    return out


def add_blob(img, w, h, cx, cy, rx, ry, color, strength=1.0, rotation=0.0, power=1.9, mode="normal"):
    """Soft elliptical colour field in normalised square units (x in -1..1)."""
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    x = (xx / w) * 2 - 1
    y = (yy / w) * 2 - (h / w)
    dx = (x - cx) * math.cos(rotation) + (y - cy) * math.sin(rotation)
    dy = -(x - cx) * math.sin(rotation) + (y - cy) * math.cos(rotation)
    d = (dx / rx) ** 2 + (dy / ry) ** 2
    m = np.clip(np.exp(-d * power) * strength, 0, 1)
    c = hex_rgb(color)
    if mode == "screen":
        base = img / 255.0
        return (1 - (1 - base) * (1 - m[..., None] * c[None, None, :] / 255.0 * 0.9)) * 255.0
    # normal alpha blend over
    return img * (1 - m[..., None]) + c[None, None, :] * m[..., None]


def grid_img(arr):
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")


def bezier(p, t):
    (x0, y0), (x1, y1), (x2, y2), (x3, y3) = p
    mt = 1 - t
    x = mt**3 * x0 + 3 * mt**2 * t * x1 + 3 * mt * t**2 * x2 + t**3 * x3
    y = mt**3 * y0 + 3 * mt**2 * t * y1 + 3 * mt * t**2 * y2 + t**3 * y3
    return x, y


def mix_color(a, b, t):
    ca, cb = np.array(a, dtype=np.float32), np.array(b, dtype=np.float32)
    return tuple(int(v) for v in np.clip(ca + (cb - ca) * t, 0, 255))


def darken(c, f):
    return tuple(int(max(0, min(255, v * f))) for v in c)


def lighten(c, f):
    return tuple(int(min(255, v + (255 - v) * f)) for v in c)


def draw_ribbon3d(
    base: Image.Image,
    pts,
    width,
    colors,
    *,
    alpha=0.92,
    highlight=0.85,
    shadow=True,
    blur=1.2,
    twist=0.35,
    steps=220,
):
    """Draws a glossy, tapered, colour-shifting 3D silk ribbon."""
    w, h = base.size
    # --- shadow -------------------------------------------------------------
    if shadow:
        smask = Image.new("L", (w, h), 0)
        sd = ImageDraw.Draw(smask)
        ox, oy = 10, 22
        for i in range(steps + 1):
            t = i / steps
            x, y = bezier(pts, t)
            rw = width * (0.30 + 0.70 * math.sin(math.pi * t) ** 0.55) * (0.82 + 0.18 * math.sin(t * 9.0))
            sd.ellipse((x - rw * 0.5 + ox, y - rw * 0.32 + oy, x + rw * 0.5 + ox, y + rw * 0.32 + oy), fill=95)
        smask = smask.filter(ImageFilter.GaussianBlur(34))
        base = Image.composite(Image.new("RGB", (w, h), darken(rgb(colors[len(colors) // 2]), 0.25)), base, smask)

    # --- ribbon geometry -----------------------------------------------------
    def color_at(t):
        n = len(colors) - 1
        f = min(0.9999, max(0.0, t)) * n
        i = int(f)
        return mix_color(rgb(colors[i]), rgb(colors[i + 1]), f - i)

    def width_at(t):
        # tapered ends + gentle twist pulses
        return width * (0.16 + 0.84 * math.sin(math.pi * t) ** 0.48) * (0.84 + 0.16 * math.sin(t * math.pi * 2.4 + 0.5))

    layer = Image.new("RGB", (w, h), (0, 0, 0))
    mask = Image.new("L", (w, h), 0)
    ld, md = ImageDraw.Draw(layer), ImageDraw.Draw(mask)
    # layers from outside to inside: body -> inner lit face -> specular highlight
    passes = [
        (1.00, 0.0, 0.00, 1.00),   # outer edge, slightly dark
        (0.88, 0.10, 0.05, 1.00),  # main body
        (0.62, 0.26, 0.10, 0.95),  # lit face, shifted toward highlight
        (0.34, 0.46, 0.24, 0.90),  # bright face
        (0.12, 0.70, 0.26, 0.86),  # specular strip
    ]
    rot = 0.0
    for scale, lift, off, a_mul in passes:
        prev = None
        for i in range(steps * 2 + 1):
            t = i / (steps * 2)
            x, y = bezier(pts, t)
            # local normal
            x1, y1 = bezier(pts, min(1, t + 0.002))
            x0, y0 = bezier(pts, max(0, t - 0.002))
            tx, ty = x1 - x0, y1 - y0
            ln = math.hypot(tx, ty) + 1e-6
            nx, ny = -ty / ln, tx / ln
            tw = twist * math.sin(t * math.pi * 2.0 + 0.7) * 0.35
            px = x + nx * (width_at(t) * tw + width_at(t) * off * (1 if scale < 0.8 else 1))
            py = y + ny * (width_at(t) * tw + width_at(t) * off)
            cw = max(1.0, width_at(t) * scale)
            base_c = color_at(t)
            col = lighten(base_c, lift) if lift > 0 else darken(base_c, 1.0)
            if lift >= 0.7:
                col = lighten(base_c, 0.82)
            alpha_step = int(255 * a_mul)
            cur = (px, py, cw, tuple(int(v) for v in col), alpha_step)
            if prev is not None:
                ppx, ppy, pcw, pcol, pa = prev
                ld.line((ppx, ppy, px, py), fill=pcol, width=max(1, int((pcw + cw) * 0.5)))
                md.line((ppx, ppy, px, py), fill=pa, width=max(1, int((pcw + cw) * 0.5)))
                r = cw * 0.5
                ld.ellipse((px - r, py - r, px + r, py + r), fill=col)
                md.ellipse((px - r, py - r, px + r, py + r), fill=alpha_step)
            prev = cur

    if blur > 0:
        layer = layer.filter(ImageFilter.GaussianBlur(blur))
        mask = mask.filter(ImageFilter.GaussianBlur(blur))
    mask = mask.point(lambda v: int(v * alpha))
    # keep a little of what was below through the ribbon (silk translucency)
    body = Image.blend(layer, base, 0.08)
    return Image.composite(body, base, mask)


def add_glow(base: Image.Image, cx, cy, radius, color, alpha=0.5):
    w, h = base.size
    arr = np.asarray(base, dtype=np.float32)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    d = ((xx - cx) ** 2 + (yy - cy) ** 2) / (radius * radius)
    m = (np.exp(-d * 2.2) * alpha)[..., None]
    c = hex_rgb(color)
    arr = arr * (1 - m) + c * m + arr * m * 0.15  # screen-ish glow
    return grid_img(arr)


def finish(base: Image.Image, name: str, *, grain=2.4, top_scrim=0.0, bottom_scrim=0.0, contrast=1.0, out_w=W, out_h=H, quality=91):
    arr = np.asarray(base, dtype=np.float32)
    h, w, _ = arr.shape
    yy = np.linspace(0, 1, h, dtype=np.float32)[:, None]
    if top_scrim > 0:
        arr *= 1.0 - top_scrim * (1 - smoothstep(0.0, 0.15, yy))[..., None]
    if bottom_scrim > 0:
        arr *= 1.0 - bottom_scrim * smoothstep(0.80, 1.0, yy)[..., None]
    if contrast != 1.0:
        arr = (arr / 255.0 - 0.5) * contrast + 0.5
        arr *= 255.0
    rng = np.random.default_rng(abs(hash(name)) % (2**32))
    arr += rng.normal(0.0, grain, (h, w, 1)).astype(np.float32)
    im = grid_img(arr).resize((out_w, out_h), Image.Resampling.LANCZOS)
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    path = OUT_DIR / f"{name}.webp"
    im.save(path, "WEBP", quality=quality, method=6)
    print(f"wrote {path.name} ({path.stat().st_size / 1024:.0f} KB)")
    return im


# ---------------------------------------------------------------------------
# Presets
# ---------------------------------------------------------------------------

def mint_breeze():
    w, h = RW, RH
    arr = base_gradient(w, h, [(0.0, "#E9F7F0"), (0.22, "#D8F1EC"), (0.48, "#B5E4EC"), (0.74, "#9BD9D9"), (1.0, "#86CDD4")], angle=64)
    arr = add_blob(arr, w, h, -0.62, -0.62, 0.82, 0.62, "#F7FBEF", 0.95)
    arr = add_blob(arr, w, h, 0.72, -0.25, 0.62, 0.92, "#74C8F5", 0.62)
    arr = add_blob(arr, w, h, 0.42, 0.55, 0.86, 0.70, "#67DDBE", 0.55)
    arr = add_blob(arr, w, h, -0.72, 0.58, 0.70, 0.70, "#FFE9B0", 0.44)
    arr = add_blob(arr, w, h, -0.15, 1.15, 0.95, 0.58, "#3D9CB7", 0.55)
    base = grid_img(arr)

    # large translucent glass ribbon with mint / sky gradient, diagonal bottom-left -> top-right
    base = draw_ribbon3d(
        base,
        [(0.08 * w, 0.90 * h), (0.35 * w, 0.74 * h), (0.50 * w, 0.40 * h), (0.96 * w, 0.16 * h)],
        width=0.135 * w,
        colors=["#3EC7C0", "#67D9F8", "#E9FBFF", "#9EE8D9"],
        alpha=0.86, highlight=0.9, shadow=True, blur=1.5, twist=0.25,
    )
    # second, slimmer silk crossing below
    base = draw_ribbon3d(
        base,
        [(-0.08 * w, 0.70 * h), (0.22 * w, 0.56 * h), (0.56 * w, 0.72 * h), (1.08 * w, 0.54 * h)],
        width=0.062 * w,
        colors=["#2F9FC4", "#73D3EE", "#F8FFFD", "#72D9C2"],
        alpha=0.72, highlight=0.85, shadow=True, blur=1.2, twist=0.35,
    )
    base = draw_ribbon3d(
        base,
        [(0.14 * w, 1.03 * h), (0.30 * w, 0.84 * h), (0.62 * w, 0.82 * h), (0.88 * w, 0.62 * h)],
        width=0.085 * w,
        colors=["#2C8FA8", "#53C1D9", "#C7F5F2", "#80D9C3"],
        alpha=0.66, highlight=0.75, shadow=True, blur=1.5, twist=0.3,
    )
    base = add_glow(base, 0.72 * w, 0.2 * h, 0.35 * w, "#FFFFFF", 0.28)
    return finish(base, "mint_breeze", grain=2.2, top_scrim=0.015, contrast=1.03)


def sakura_mist():
    w, h = RW, RH
    arr = base_gradient(w, h, [(0.0, "#FFF3EC"), (0.22, "#FFE3E6"), (0.48, "#F6D5EF"), (0.74, "#E4CFEF"), (1.0, "#CDD3F7")], angle=58)
    arr = add_blob(arr, w, h, -0.66, -0.66, 0.80, 0.62, "#FFFBF2", 0.96)
    arr = add_blob(arr, w, h, 0.74, -0.18, 0.62, 0.90, "#FFB8CC", 0.66)
    arr = add_blob(arr, w, h, 0.44, 0.62, 0.85, 0.72, "#FFC0A8", 0.52)
    arr = add_blob(arr, w, h, -0.72, 0.54, 0.70, 0.74, "#C9B6FF", 0.60)
    arr = add_blob(arr, w, h, -0.10, 1.18, 0.95, 0.58, "#6C79D8", 0.52)
    base = grid_img(arr)

    base = draw_ribbon3d(
        base,
        [(0.02 * w, 0.84 * h), (0.32 * w, 0.70 * h), (0.52 * w, 0.36 * h), (0.98 * w, 0.18 * h)],
        width=0.14 * w,
        colors=["#B48CEB", "#F08CC3", "#FFF0E8", "#FFC3A8"],
        alpha=0.88, highlight=0.9, shadow=True, blur=1.5, twist=0.3,
    )
    base = draw_ribbon3d(
        base,
        [(-0.06 * w, 0.62 * h), (0.26 * w, 0.48 * h), (0.60 * w, 0.68 * h), (1.08 * w, 0.48 * h)],
        width=0.066 * w,
        colors=["#8A6AD6", "#D482E0", "#FFE9F2", "#FFB6C9"],
        alpha=0.72, highlight=0.85, shadow=True, blur=1.2, twist=0.4,
    )
    base = draw_ribbon3d(
        base,
        [(0.20 * w, 1.02 * h), (0.38 * w, 0.82 * h), (0.66 * w, 0.84 * h), (0.92 * w, 0.62 * h)],
        width=0.09 * w,
        colors=["#7A6DD0", "#C790E8", "#FFE5D6", "#FFB6B2"],
        alpha=0.66, highlight=0.8, shadow=True, blur=1.5, twist=0.3,
    )
    base = add_glow(base, 0.74 * w, 0.22 * h, 0.34 * w, "#FFFFFF", 0.26)
    return finish(base, "sakura_mist", grain=2.2, top_scrim=0.01, contrast=1.03)


def ocean_bloom():
    w, h = RW, RH
    arr = base_gradient(w, h, [(0.0, "#040A17"), (0.20, "#07182D"), (0.46, "#0A2A45"), (0.72, "#0A3550"), (1.0, "#04101F")], angle=72)
    arr = add_blob(arr, w, h, 0.72, -0.45, 0.72, 0.92, "#1D43C8", 0.65)
    arr = add_blob(arr, w, h, -0.68, 0.05, 0.62, 0.78, "#0A7A8F", 0.62)
    arr = add_blob(arr, w, h, 0.42, 0.62, 0.82, 0.70, "#0B7A9A", 0.60)
    arr = add_blob(arr, w, h, -0.38, 1.15, 0.92, 0.56, "#1A2D9C", 0.56)
    base = grid_img(arr)

    base = draw_ribbon3d(
        base,
        [(0.02 * w, 0.88 * h), (0.30 * w, 0.72 * h), (0.50 * w, 0.36 * h), (0.98 * w, 0.14 * h)],
        width=0.14 * w,
        colors=["#136BA8", "#22B8D6", "#9DF4FF", "#3D7BFF"],
        alpha=0.90, highlight=0.9, shadow=True, blur=1.5, twist=0.3,
    )
    base = draw_ribbon3d(
        base,
        [(-0.06 * w, 0.62 * h), (0.26 * w, 0.48 * h), (0.60 * w, 0.70 * h), (1.08 * w, 0.46 * h)],
        width=0.064 * w,
        colors=["#1B4FC2", "#3F8DFF", "#D7F6FF", "#36D3E8"],
        alpha=0.74, highlight=0.86, shadow=True, blur=1.2, twist=0.4,
    )
    base = draw_ribbon3d(
        base,
        [(0.16 * w, 1.02 * h), (0.36 * w, 0.82 * h), (0.66 * w, 0.84 * h), (0.92 * w, 0.64 * h)],
        width=0.09 * w,
        colors=["#0A3C8A", "#1C7DD0", "#7FE3F2", "#3E53DB"],
        alpha=0.68, highlight=0.8, shadow=True, blur=1.5, twist=0.3,
    )
    base = add_glow(base, 0.68 * w, 0.18 * h, 0.30 * w, "#4AA8FF", 0.20)
    return finish(base, "ocean_bloom", grain=2.4, top_scrim=0.12, bottom_scrim=0.08, contrast=1.05)


def ember_dusk():
    w, h = RW, RH
    arr = base_gradient(w, h, [(0.0, "#130B1C"), (0.20, "#1F0D29"), (0.46, "#361231"), (0.72, "#2A1028"), (1.0, "#0D0817")], angle=68)
    arr = add_blob(arr, w, h, 0.72, -0.45, 0.72, 0.92, "#6A2BBB", 0.62)
    arr = add_blob(arr, w, h, -0.68, 0.03, 0.64, 0.80, "#BE2F6C", 0.60)
    arr = add_blob(arr, w, h, 0.42, 0.64, 0.82, 0.70, "#D95A35", 0.60)
    arr = add_blob(arr, w, h, -0.38, 1.15, 0.92, 0.56, "#4B269B", 0.56)
    base = grid_img(arr)

    base = draw_ribbon3d(
        base,
        [(0.02 * w, 0.88 * h), (0.30 * w, 0.72 * h), (0.50 * w, 0.36 * h), (0.98 * w, 0.14 * h)],
        width=0.14 * w,
        colors=["#8E2C9E", "#F0557E", "#FFE0B8", "#FFA04D"],
        alpha=0.90, highlight=0.9, shadow=True, blur=1.5, twist=0.3,
    )
    base = draw_ribbon3d(
        base,
        [(-0.06 * w, 0.62 * h), (0.26 * w, 0.48 * h), (0.60 * w, 0.70 * h), (1.08 * w, 0.46 * h)],
        width=0.064 * w,
        colors=["#5B2CB8", "#C74BB8", "#FFE7E0", "#FF9A66"],
        alpha=0.74, highlight=0.86, shadow=True, blur=1.2, twist=0.4,
    )
    base = draw_ribbon3d(
        base,
        [(0.16 * w, 1.02 * h), (0.36 * w, 0.82 * h), (0.66 * w, 0.84 * h), (0.92 * w, 0.64 * h)],
        width=0.09 * w,
        colors=["#69247C", "#C53D72", "#FFB489", "#8C4CD6"],
        alpha=0.68, highlight=0.8, shadow=True, blur=1.5, twist=0.3,
    )
    base = add_glow(base, 0.68 * w, 0.18 * h, 0.30 * w, "#FF8A66", 0.18)
    return finish(base, "ember_dusk", grain=2.4, top_scrim=0.12, bottom_scrim=0.10, contrast=1.05)


def graphite_flow():
    w, h = RW, RH
    arr = base_gradient(w, h, [(0.0, "#090B10"), (0.20, "#0F131B"), (0.46, "#192131"), (0.72, "#131926"), (1.0, "#07090D")], angle=76)
    arr = add_blob(arr, w, h, 0.72, -0.45, 0.72, 0.92, "#2D4F97", 0.58)
    arr = add_blob(arr, w, h, -0.68, 0.04, 0.64, 0.80, "#3B4A5D", 0.58)
    arr = add_blob(arr, w, h, 0.42, 0.64, 0.82, 0.70, "#1F5A78", 0.58)
    arr = add_blob(arr, w, h, -0.38, 1.15, 0.92, 0.56, "#1C2F5E", 0.56)
    base = grid_img(arr)

    base = draw_ribbon3d(
        base,
        [(0.02 * w, 0.88 * h), (0.30 * w, 0.72 * h), (0.50 * w, 0.36 * h), (0.98 * w, 0.14 * h)],
        width=0.14 * w,
        colors=["#273D6E", "#4A7DC5", "#E6F0FF", "#6E9CDA"],
        alpha=0.86, highlight=0.88, shadow=True, blur=1.5, twist=0.3,
    )
    base = draw_ribbon3d(
        base,
        [(-0.06 * w, 0.62 * h), (0.26 * w, 0.48 * h), (0.60 * w, 0.70 * h), (1.08 * w, 0.46 * h)],
        width=0.064 * w,
        colors=["#2A3347", "#5C7EA8", "#EAF2FF", "#3D7AD1"],
        alpha=0.70, highlight=0.84, shadow=True, blur=1.2, twist=0.4,
    )
    base = draw_ribbon3d(
        base,
        [(0.16 * w, 1.02 * h), (0.36 * w, 0.82 * h), (0.66 * w, 0.84 * h), (0.92 * w, 0.64 * h)],
        width=0.09 * w,
        colors=["#1B2740", "#38567C", "#B7D1F2", "#4B61A0"],
        alpha=0.64, highlight=0.78, shadow=True, blur=1.5, twist=0.3,
    )
    base = add_glow(base, 0.68 * w, 0.18 * h, 0.30 * w, "#6EA2FF", 0.16)
    return finish(base, "graphite_flow", grain=2.3, top_scrim=0.12, bottom_scrim=0.10, contrast=1.05)


if __name__ == "__main__":
    mint_breeze()
    sakura_mist()
    ocean_bloom()
    ember_dusk()
    graphite_flow()
