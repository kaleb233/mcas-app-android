#!/usr/bin/env python3
"""Contact sheets of the screenshot matrix for reviews: one JPEG per screen with all variants side by side.

Usage: python3 scripts/contact_sheets.py [screenshots dir] [output dir]
(defaults: app/src/test/screenshots, docs/design). Needs Pillow.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ORDER = ["light_de_small", "light_en_small", "dark_de_small", "dark_en_small", "light_de_small_font130",
         "light_de_small_font200", "light_de_large", "light_en_large", "dark_de_large", "dark_en_large"]
WIDTH = 270  # one phone, in pixels
GAP = 16
LABEL = 28


def font(size):
    for name in ["DejaVuSans.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"]:
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def sheet(images, title, out):
    scaled = []
    for name, path in images:
        im = Image.open(path).convert("RGB")
        scale = WIDTH / im.width
        scaled.append((name, im.resize((WIDTH, round(im.height * scale)), Image.LANCZOS)))
    columns = min(5, len(scaled))
    rows = [scaled[i:i + columns] for i in range(0, len(scaled), columns)]
    row_heights = [max(im.height for _, im in row) + LABEL for row in rows]
    width = columns * WIDTH + (columns + 1) * GAP
    height = 48 + sum(row_heights) + (len(rows) + 1) * GAP
    canvas = Image.new("RGB", (width, height), (232, 236, 234))
    draw = ImageDraw.Draw(canvas)
    draw.text((GAP, 14), title, fill=(20, 24, 23), font=font(22))
    y = 48 + GAP
    for row, row_height in zip(rows, row_heights):
        x = GAP
        for name, im in row:
            draw.text((x, y), name, fill=(60, 66, 64), font=font(15))
            canvas.paste(im, (x, y + LABEL))
            x += WIDTH + GAP
        y += row_height + GAP
    canvas.save(out, "JPEG", quality=82, optimize=True)


def main():
    source = Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/test/screenshots")
    target = Path(sys.argv[2] if len(sys.argv) > 2 else "docs/design")
    target.mkdir(parents=True, exist_ok=True)
    for screen in sorted(p for p in source.iterdir() if p.is_dir()):
        files = {p.stem: p for p in screen.glob("*.png")}
        main_shots = [(n, files[n]) for n in ORDER if n in files]
        end_shots = [(n, files[n]) for n in sorted(files) if n.endswith("_end")]
        if main_shots:
            sheet(main_shots + end_shots, screen.name, target / f"{screen.name}.jpg")
    print("written to", target)


if __name__ == "__main__":
    main()
