#!/usr/bin/env python3
"""
outline-wordmark.py — Convert the titlecase 'Swell' wordmark into permanent outlined
SVG paths using fontTools and a local Manrope-ExtraBold.ttf font file.

Usage:
  python3 tools/outline-wordmark.py --font /path/to/Manrope-ExtraBold.ttf
  python3 tools/outline-wordmark.py --font /path/to/Manrope-ExtraBold.ttf --out /tmp/test.svg
"""
import argparse
import json
from pathlib import Path
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen

ROOT = Path(__file__).resolve().parent.parent


def outline_text(font_path: Path, text: str = "Swell", tracking_em: float = -0.03, target_height: float = 160.0):
    font = TTFont(str(font_path))
    cmap = font.getBestCmap()
    glyph_set = font.getGlyphSet()
    hmtx = font["hmtx"]
    upm = font["head"].unitsPerEm
    tracking_units = tracking_em * upm

    kern_table = {}
    if "kern" in font:
        for st in font["kern"].kernTables:
            if hasattr(st, "kernTable"):
                kern_table.update(st.kernTable)

    # First compute total raw bounds (y-up)
    cursor_x = 0.0
    prev_glyph = None
    glyph_runs = []
    min_x = float("inf")
    min_y = float("inf")
    max_x = float("-inf")
    max_y = float("-inf")

    for ch in text:
        gname = cmap.get(ord(ch))
        if not gname:
            raise ValueError(f"Character {ch!r} missing from {font_path}")
        if prev_glyph is not None:
            cursor_x += kern_table.get((prev_glyph, gname), 0)
            cursor_x += tracking_units
        bpen = BoundsPen(glyph_set)
        glyph_set[gname].draw(bpen)
        if bpen.bounds:
            gx0, gy0, gx1, gy1 = bpen.bounds
            min_x = min(min_x, cursor_x + gx0)
            min_y = min(min_y, gy0)
            max_x = max(max_x, cursor_x + gx1)
            max_y = max(max_y, gy1)
        glyph_runs.append((gname, cursor_x))
        cursor_x += hmtx[gname][0]
        prev_glyph = gname

    raw_w = max_x - min_x
    raw_h = max_y - min_y
    scale = target_height / raw_h
    pad_x = 12.0
    pad_y = 20.0
    vb_w = round(raw_w * scale + 2 * pad_x, 2)
    vb_h = round(raw_h * scale + 2 * pad_y, 2)

    svg_parts = []
    for gname, gx in glyph_runs:
        spen = SVGPathPen(glyph_set)
        # Flip Y and translate so (min_x, max_y) maps to (pad_x, pad_y)
        tx = pad_x + (gx - min_x) * scale
        ty = pad_y + max_y * scale
        tpen = TransformPen(spen, (scale, 0, 0, -scale, tx, ty))
        glyph_set[gname].draw(tpen)
        d = spen.getCommands()
        if d:
            svg_parts.append(d)

    full_d = " ".join(svg_parts)
    font_name = font["name"].getDebugName(4) or font_path.name
    svg = (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {vb_w} {vb_h}" width="{vb_w}" height="{vb_h}">\n'
        f'  <!-- Outlined wordmark generated from {font_name} ({font_path.name}), tracking {tracking_em}em -->\n'
        f'  <path id="swell-wordmark" d="{full_d}" fill="#292B2D"/>\n'
        f'</svg>\n'
    )
    return svg, font_name, vb_w, vb_h


def main():
    parser = argparse.ArgumentParser(description="Outline Swell wordmark to SVG path.")
    parser.add_argument("--font", type=Path, required=True, help="Path to Manrope-ExtraBold.ttf")
    parser.add_argument("--out", type=Path, default=ROOT / "shared" / "swell-wordmark-outlined.svg")
    args = parser.parse_args()

    shared = json.loads((ROOT / "shared" / "shared-tokens.json").read_text(encoding="utf-8"))
    typo = shared["typography"]
    svg, font_name, w, h = outline_text(args.font, typo["wordmark"], typo["letterSpacingEm"])
    args.out.write_text(svg, encoding="utf-8")
    print(f"Wrote outlined wordmark ({font_name}, {w}x{h}) -> {args.out}")
    if "manrope" not in font_name.lower():
        print("WARN: Font does not appear to be Manrope. Use Manrope-ExtraBold.ttf for final suite parity.")


if __name__ == "__main__":
    main()
