#!/usr/bin/env python3
"""
validate-and-proofs.py — Verify geometric invariance, zero centering circles,
Android adaptive safe-zone clearance, and token consistency; render PNG proof
sheets; write validation/validation-report.json and package-manifest.json.
"""
import hashlib
import importlib.util
import json
import math
import re
import sys
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SVG_NS = "http://www.w3.org/2000/svg"


def load_derive_module():
    spec = importlib.util.spec_from_file_location("derive_assets", ROOT / "tools" / "derive-assets.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def extract_all_points(d: str):
    nums = [float(x) for x in re.findall(r"-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?", d)]
    return [(nums[i], nums[i + 1]) for i in range(0, len(nums) - 1, 2)]


def find_font(bold=True, size=20):
    from PIL import ImageFont
    candidates = [
        "/usr/share/fonts/truetype/noto/NotoSans-ExtraBold.ttf" if bold else "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
        "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/noto/NotoSans-Medium.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    ]
    for c in candidates:
        if Path(c).exists():
            return ImageFont.truetype(c, size)
    return ImageFont.load_default()


def render_proof_sheets(derive, shared, rear_d, front_d):
    import numpy as np
    from PIL import Image, ImageDraw

    val_dir = ROOT / "validation"
    val_dir.mkdir(parents=True, exist_ok=True)
    rear_cmds = derive.parse_svg_path_commands(rear_d)
    front_cmds = derive.parse_svg_path_commands(front_d)

    f_title = find_font(True, 34)
    f_sub = find_font(False, 17)
    f_h2 = find_font(True, 22)
    f_lbl = find_font(True, 16)
    f_meta = find_font(False, 13)
    f_wm_lg = find_font(True, 72)

    channels = ["stable", "preview", "dev"]
    ch_toks = {c: json.loads((ROOT / c / "tokens.json").read_text(encoding="utf-8")) for c in channels}

    def hex_rgb(h):
        h = h.lstrip("#")
        return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))

    def mask_circle(img):
        s = img.size[0]
        m = Image.new("L", (s, s), 0)
        ImageDraw.Draw(m).ellipse((0, 0, s - 1, s - 1), fill=255)
        out = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        out.paste(img, (0, 0), m)
        return out

    # --- Sheet 1: Channels, Adaptive Masks & Suite Strip ---
    W, H = 1600, 1080
    sheet = Image.new("RGB", (W, H), (247, 246, 243))
    draw = ImageDraw.Draw(sheet)

    draw.text((56, 40), "Swell — Brand Source Package Proof", font=f_title, fill=(41, 43, 45))
    draw.text((56, 86), "Studio Emerald · Dual Ribbons · 1024x1024 (rx=228) · 1.18x scale · -12 deg tilt · 145 deg gradient · 78% rear opacity · 0.82x adaptive", font=f_sub, fill=(95, 100, 106))

    # Three channel cards
    card_w, card_h = 472, 480
    for idx, ch in enumerate(channels):
        cx = 56 + idx * (card_w + 36)
        cy = 136
        tok = ch_toks[ch]
        is_dark = (ch == "dev")
        draw.rounded_rectangle((cx, cy, cx + card_w, cy + card_h), radius=24, fill=(255, 255, 255), outline=(224, 222, 217), width=2)

        icon = derive.render_icon_pil(rear_cmds, front_cmds, shared, tok, 256, rounded=True, adaptive_scale=False)
        sheet.paste(icon, (cx + 32, cy + 32), icon)

        # Adaptive circle & monochrome preview on right side of card
        mask_sq = derive.render_icon_pil(rear_cmds, front_cmds, shared, tok, 128, rounded=False, adaptive_scale=True)
        circ = mask_circle(mask_sq)
        sheet.paste(circ, (cx + 312, cy + 32), circ)

        mono = derive.render_icon_pil(rear_cmds, front_cmds, shared, tok, 108, rounded=False, adaptive_scale=True, bg=False, monochrome=True)
        draw.rounded_rectangle((cx + 312, cy + 178, cx + 440, cy + 288), radius=24, fill=(235, 240, 237))
        sheet.paste(mono, (cx + 322, cy + 178), mono)

        draw.text((cx + 32, cy + 312), f"{ch.upper()}  —  {tok['paletteName']}", font=f_lbl, fill=(41, 43, 45))
        draw.text((cx + 312, cy + 294), "Adaptive + Mono", font=f_meta, fill=(110, 115, 120))

        # Swatch row
        for si, st in enumerate(tok["gradient"]["stops"]):
            sx = cx + 32 + si * 138
            sy = cy + 348
            draw.rounded_rectangle((sx, sy, sx + 124, sy + 56), radius=10, fill=hex_rgb(st["color"]), outline=(210, 210, 210))
            draw.text((sx, sy + 64), f"{st['offset']}  {st['color']}", font=f_meta, fill=(65, 70, 75))
        draw.text((cx + 32, cy + 440), f"Shadow opacity: {tok['shadowOpacity']:.2f}  |  Mark: {tok['markFill']}", font=f_meta, fill=(120, 124, 130))

    # Safe-zone inspection + dark surface test (bottom left)
    by = 648
    draw.rounded_rectangle((56, by, 760, by + 372), radius=24, fill=(255, 255, 255), outline=(224, 222, 217), width=2)
    draw.text((88, by + 24), "Adaptive Safe-Zone (61.1% / 66:108) & Dark Surface", font=f_h2, fill=(41, 43, 45))

    st_tok = ch_toks["stable"]
    sz_img = derive.render_icon_pil(rear_cmds, front_cmds, shared, st_tok, 260, rounded=False, adaptive_scale=True)
    # Draw dashed-style safe zone circle overlay ONLY on proof sheet
    ov = Image.new("RGBA", (260, 260), (0, 0, 0, 0))
    od = ImageDraw.Draw(ov)
    r_sz = 260 * (66.0 / 108.0) / 2.0
    for deg in range(0, 360, 8):
        od.arc((130 - r_sz, 130 - r_sz, 130 + r_sz, 130 + r_sz), deg, deg + 4, fill=(255, 249, 240, 220), width=2)
    r_outer = 260 * (72.0 / 108.0) / 2.0
    od.ellipse((130 - r_outer, 130 - r_outer, 130 + r_outer, 130 + r_outer), outline=(255, 249, 240, 95), width=1)
    sz_comp = Image.alpha_composite(sz_img, ov)
    sheet.paste(sz_comp, (88, by + 72), sz_comp)
    draw.text((88, by + 340), "Dashed: 66/108 safe | Thin: 72/108", font=f_meta, fill=(110, 115, 120))

    # Dark surface tile
    draw.rounded_rectangle((396, by + 72, 728, by + 332), radius=20, fill=(24, 26, 27))
    st_200 = derive.render_icon_pil(rear_cmds, front_cmds, shared, st_tok, 180, rounded=True, adaptive_scale=False)
    sheet.paste(st_200, (472, by + 112), st_200)
    draw.text((430, by + 340), "Launcher icon on #181A1B dark surface", font=f_meta, fill=(110, 115, 120))

    # Suite palette comparison & size ladder (bottom right)
    draw.rounded_rectangle((792, by, 1544, by + 372), radius=24, fill=(255, 255, 255), outline=(224, 222, 217), width=2)
    draw.text((824, by + 24), "Size Ladder (128 - 24px) & Suite Palette", font=f_h2, fill=(41, 43, 45))

    lx = 824
    for px in (128, 96, 64, 48, 36, 24):
        im = derive.render_icon_pil(rear_cmds, front_cmds, shared, st_tok, px, rounded=True, adaptive_scale=False)
        sheet.paste(im, (lx, by + 76 + (128 - px) // 2), im)
        draw.text((lx + max(0, px // 2 - 12), by + 214), f"{px}", font=f_meta, fill=(100, 105, 110))
        lx += px + 34

    root_tok = json.loads((ROOT / "swell-brand-tokens.json").read_text(encoding="utf-8"))
    sx = 824
    for name, stops in root_tok["suiteReference"].items():
        draw.rounded_rectangle((sx, by + 258, sx + 104, by + 318), radius=14, fill=hex_rgb(stops[1]))
        draw.rounded_rectangle((sx + 6, by + 264, sx + 34, by + 286), radius=6, fill=hex_rgb(stops[0]))
        draw.rounded_rectangle((sx + 70, by + 290, sx + 98, by + 312), radius=6, fill=hex_rgb(stops[2]))
        lbl = f"{name.title()} *" if name == "swell" else name.title()
        draw.text((sx + 6, by + 328), lbl, font=f_lbl if name == "swell" else f_meta, fill=(20, 102, 51) if name == "swell" else (70, 75, 80))
        sx += 116

    sheet.save(val_dir / "proof-sheet-channels.png")

    # --- Sheet 2: Lockups Preview (Light & Dark) ---
    lw, lh = 1280, 720
    lsheet = Image.new("RGB", (lw, lh), (255, 249, 240))
    ld = ImageDraw.Draw(lsheet)
    ld.rectangle((0, 360, lw, lh), fill=(41, 43, 45))

    icon_h = derive.render_icon_pil(rear_cmds, front_cmds, shared, st_tok, 160, rounded=True, adaptive_scale=False)
    lsheet.paste(icon_h, (96, 100), icon_h)
    ld.text((292, 136), "Swell", font=f_wm_lg, fill=(41, 43, 45))

    lsheet.paste(icon_h, (880, 62), icon_h)
    ld.text((868, 242), "Swell", font=f_wm_lg, fill=(41, 43, 45))

    lsheet.paste(icon_h, (96, 460), icon_h)
    ld.text((292, 496), "Swell", font=f_wm_lg, fill=(255, 249, 240))

    lsheet.paste(icon_h, (880, 422), icon_h)
    ld.text((868, 602), "Swell", font=f_wm_lg, fill=(255, 249, 240))

    ld.text((32, 16), "Lockup proof — Preview fallback font (run tools/outline-wordmark.py with Manrope-ExtraBold.ttf for final outlines)", font=f_meta, fill=(100, 100, 100))
    ld.text((32, 376), "Cream #FFF9F0 on Charcoal #292B2D", font=f_meta, fill=(180, 180, 180))
    lsheet.save(val_dir / "proof-sheet-lockups.png")

    return val_dir / "proof-sheet-channels.png"


def main():
    derive = load_derive_module()
    shared = json.loads((ROOT / "shared" / "shared-tokens.json").read_text(encoding="utf-8"))
    rear_d, front_d = derive.load_canonical_paths()
    channels = ["stable", "preview", "dev"]

    errors = []
    warnings = []
    checked_svgs = 0

    # 1. Zero centering circles & geometric invariance across all SVGs
    for svg_path in sorted(ROOT.rglob("*.svg")):
        checked_svgs += 1
        tree = ET.parse(svg_path)
        root = tree.getroot()
        circles = root.findall(f".//{{{SVG_NS}}}circle")
        if circles:
            errors.append(f"Centering circle violation: {svg_path.relative_to(ROOT)} has {len(circles)} <circle> element(s).")
        r_el = root.find(f".//{{{SVG_NS}}}path[@id='ribbon-rear']")
        f_el = root.find(f".//{{{SVG_NS}}}path[@id='ribbon-front']")
        if r_el is not None and r_el.attrib.get("d", "").strip() != rear_d:
            errors.append(f"Geometric drift in ribbon-rear: {svg_path.relative_to(ROOT)}")
        if f_el is not None and f_el.attrib.get("d", "").strip() != front_d:
            errors.append(f"Geometric drift in ribbon-front: {svg_path.relative_to(ROOT)}")

    # 2. Safe-zone clearance check
    pts = extract_all_points(rear_d) + extract_all_points(front_d)
    max_r = max(math.hypot(x - 512.0, y - 512.0) for x, y in pts)
    adapt_scale = shared["geometry"]["adaptiveForegroundScale"]
    max_r_adapt = max_r * adapt_scale
    safe_r = 1024.0 * 66.0 / 108.0 / 2.0
    if max_r_adapt > safe_r:
        errors.append(f"Adaptive foreground exceeds safe zone: {max_r_adapt:.2f}px > {safe_r:.2f}px")

    # 3. Channel file count parity (7 SVGs + tokens.json)
    for ch in channels:
        ch_svgs = list((ROOT / ch).glob("*.svg"))
        if len(ch_svgs) != 7:
            errors.append(f"Channel {ch} expected 7 SVGs, found {len(ch_svgs)}")
        if not (ROOT / ch / "tokens.json").exists():
            errors.append(f"Channel {ch} missing tokens.json")

    # 4. Wordmark outlined status
    wordmark_outlined = (ROOT / "shared" / "swell-wordmark-outlined.svg").exists()
    if not wordmark_outlined:
        warnings.append(
            "shared/swell-wordmark-outlined.svg not present yet. "
            "Run `python3 tools/outline-wordmark.py --font /path/to/Manrope-ExtraBold.ttf` "
            "and re-run `python3 tools/derive-assets.py` to bake Manrope ExtraBold 800 paths."
        )

    # 5. Render proof sheets
    try:
        render_proof_sheets(derive, shared, rear_d, front_d)
        proofs_rendered = True
    except Exception as e:
        proofs_rendered = False
        warnings.append(f"Proof sheet rendering skipped: {e}")

    report = {
        "app": "swell",
        "validatedAt": datetime.now(timezone.utc).isoformat(),
        "passed": len(errors) == 0,
        "checkedSvgs": checked_svgs,
        "wordmarkOutlined": wordmark_outlined,
        "proofsRendered": proofs_rendered,
        "safeZone": {
            "maxRadiusFullPx": round(max_r, 2),
            "adaptiveScale": adapt_scale,
            "maxRadiusAdaptivePx": round(max_r_adapt, 2),
            "androidSafeZoneRadiusPx": round(safe_r, 2),
            "clearancePx": round(safe_r - max_r_adapt, 2),
        },
        "errors": errors,
        "warnings": warnings,
    }
    (ROOT / "validation" / "validation-report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    # 6. Build SHA-256 package manifest
    manifest_files = {}
    for p in sorted(ROOT.rglob("*")):
        if p.is_file() and p.name != "package-manifest.json":
            rel = p.relative_to(ROOT).as_posix()
            manifest_files[rel] = {
                "bytes": p.stat().st_size,
                "sha256": sha256_file(p),
            }

    manifest = {
        "app": "swell",
        "repo": "iiloni/swell",
        "packageVersion": "1.0.0",
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "parity": "fetch-brand",
        "fileCount": len(manifest_files),
        "files": manifest_files,
    }
    (ROOT / "package-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

    print(json.dumps({"passed": report["passed"], "checkedSvgs": checked_svgs,
                      "manifestFiles": len(manifest_files), "errors": errors,
                      "warnings": warnings}, indent=2))
    if errors:
        sys.exit(1)


if __name__ == "__main__":
    main()
