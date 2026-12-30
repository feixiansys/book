#!/usr/bin/env python3
"""生成应用图标（书本图标，深色底 + 米色书页 + 金色书脊）。"""
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "res")

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def draw_book(img, size, glyph_scale):
    """在透明图层上画书本图形，占画面 glyph_scale 比例。"""
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    w = size * glyph_scale
    left = (size - w) / 2
    top = (size - w) / 2
    h = w * 1.18
    top = (size - h) / 2

    r = max(2, int(w * 0.055))
    # 书页
    d.rounded_rectangle([left, top, left + w, top + h], radius=r, fill=(239, 231, 214, 255))
    # 书脊
    spine = w * 0.22
    d.rounded_rectangle([left, top, left + spine, top + h], radius=r, fill=(201, 168, 106, 255))
    if spine > 2 * r:
        d.rectangle([left + spine - r, top, left + spine, top + h], fill=(201, 168, 106, 255))
    # 书页上的横线
    line_x0 = left + spine + w * 0.11
    line_x1 = left + w * 0.86
    line_h = max(1, int(w * 0.045))
    for i, ratio in enumerate((0.22, 0.36, 0.5)):
        y = top + h * ratio
        end = line_x1 if i < 2 else line_x1 - w * 0.2
        d.rounded_rectangle([line_x0, y, end, y + line_h], radius=line_h / 2,
                            fill=(150, 138, 116, 255))
    # 金色书签
    bm_w = w * 0.1
    bm_x = left + w * 0.62
    d.rectangle([bm_x, top, bm_x + bm_w, top + h * 0.3], fill=(201, 168, 106, 255))
    return layer


def make_legacy(size):
    img = Image.new("RGBA", (size * 4, size * 4), (0, 0, 0, 0))
    bg = Image.new("RGB", (size * 4, size * 4), (23, 19, 15))
    d = ImageDraw.Draw(bg)
    s4 = size * 4
    for y in range(s4):
        t = y / s4
        c = (int(36 - 14 * t), int(28 - 12 * t), int(19 - 11 * t))
        d.line([(0, y), (s4, y)], fill=c)
    mask = Image.new("L", (s4, s4), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, s4 - 1, s4 - 1], radius=int(s4 * 0.22), fill=255)
    img.paste(bg, (0, 0), mask)
    img.alpha_composite(draw_book(img, s4, 0.52))
    return img.resize((size, size), Image.LANCZOS)


for name, px in DENSITIES.items():
    folder = os.path.join(RES, "mipmap-" + name)
    os.makedirs(folder, exist_ok=True)

    legacy = make_legacy(px)
    legacy.save(os.path.join(folder, "ic_launcher.png"))

    fg_px = int(px * 2.25)  # 108dp -> 2.25x 像素密度
    fg = draw_book(Image.new("RGBA", (fg_px, fg_px), (0, 0, 0, 0)), fg_px, 0.60)
    fg.save(os.path.join(folder, "ic_launcher_fg.png"))

print("icons ok")
