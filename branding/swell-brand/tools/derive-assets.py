#!/usr/bin/env python3
"""
derive-assets.py — Deterministically derive all Swell brand SVGs, Android adaptive
resources, PWA maskable assets, and PNG/ICO rasters from canonical geometry + tokens.

Usage:
  python3 tools/derive-assets.py
  python3 tools/derive-assets.py --svg-only
  python3 tools/derive-assets.py --import-svg path/to/swell-foreground.svg
"""
import argparse
import json
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SVG_NS = "http://www.w3.org/2000/svg"


def css_angle_to_svg_coords(angle_deg: float, size: float = 1024.0):
    rad = math.radians(angle_deg)
    dx = math.sin(rad)
    dy = -math.cos(rad)
    x1 = (0.5 - 0.5 * dx) * size
    y1 = (0.5 - 0.5 * dy) * size
    x2 = (0.5 + 0.5 * dx) * size
    y2 = (0.5 + 0.5 * dy) * size
    return round(x1, 2), round(y1, 2), round(x2, 2), round(y2, 2)


def hex_to_rgb01(h: str):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4))


def load_canonical_paths():
    tree = ET.parse(ROOT / "shared" / "swell-mark-canonical.svg")
    root = tree.getroot()
    rear = root.find(f".//{{{SVG_NS}}}path[@id='ribbon-rear']")
    front = root.find(f".//{{{SVG_NS}}}path[@id='ribbon-front']")
    if rear is None or front is None:
        paths = root.findall(f".//{{{SVG_NS}}}path")
        if len(paths) < 2:
            raise ValueError("canonical SVG must contain at least 2 <path> elements.")
        rear, front = paths[0], paths[1]
    return rear.attrib["d"].strip(), front.attrib["d"].strip()


def import_external_svg(src_path: Path, rear_opacity: float):
    """Extract the two ribbon <path> d attributes from an exported Pass 2 SVG."""
    tree = ET.parse(src_path)
    root = tree.getroot()
    paths = [p.attrib["d"].strip() for p in root.findall(f".//{{{SVG_NS}}}path") if p.attrib.get("d")]
    if len(paths) < 2:
        raise ValueError(f"{src_path} does not contain 2 ribbon <path> elements (found {len(paths)}).")
    rear_d, front_d = paths[-2], paths[-1]
    canonical_svg = f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">
  <!-- Swell canonical mark geometry (imported from {src_path.name})
       NOTE: Do NOT add a centering circle to this file. -->
  <g id="swell-mark">
    <path id="ribbon-rear" d="{rear_d}" fill="#FFF9F0" fill-opacity="{rear_opacity}"/>
    <path id="ribbon-front" d="{front_d}" fill="#FFF9F0"/>
  </g>
</svg>
"""
    (ROOT / "shared" / "swell-mark-canonical.svg").write_text(canonical_svg, encoding="utf-8")
    mono_svg = f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">
  <!-- Swell monochrome canonical mark (imported from {src_path.name}) -->
  <g id="swell-mark-mono">
    <path id="ribbon-rear" d="{rear_d}" fill="#000000" fill-opacity="{rear_opacity}"/>
    <path id="ribbon-front" d="{front_d}" fill="#000000"/>
  </g>
</svg>
"""
    (ROOT / "shared" / "swell-mark-mono.svg").write_text(mono_svg, encoding="utf-8")
    print(f"Imported canonical ribbon paths from {src_path}")


def load_wordmark_fragment(fill_hex: str, height_target: float, x: float, y: float, anchor: str = "start"):
    """Return an SVG group for the wordmark, preferring outlined paths if present."""
    outlined_path = ROOT / "shared" / "swell-wordmark-outlined.svg"
    if outlined_path.exists():
        tree = ET.parse(outlined_path)
        root = tree.getroot()
        vb = [float(v) for v in root.attrib.get("viewBox", "0 0 760 220").split()]
        vw, vh = vb[2], vb[3]
        p = root.find(f".//{{{SVG_NS}}}path")
        if p is not None:
            scale = height_target / vh
            tx = x - (vw * scale / 2.0) if anchor == "middle" else x
            ty = y
            return (
                f'<g transform="translate({tx:.2f},{ty:.2f}) scale({scale:.5f})">'
                f'<path d="{p.attrib["d"]}" fill="{fill_hex}"/></g>'
            )
    # Fallback to editable Manrope <text>
    font_size = height_target * 0.855
    baseline_y = y + height_target * 0.77
    return (
        f'<text x="{x:.2f}" y="{baseline_y:.2f}" text-anchor="{anchor}" '
        f'font-family="\'Manrope\', \'Noto Sans\', sans-serif" font-size="{font_size:.1f}" '
        f'font-weight="800" letter-spacing="-0.03em" fill="{fill_hex}">Swell</text>'
    )


def gradient_defs(grad_id: str, stops: list, angle_deg: float, size: float = 1024.0):
    x1, y1, x2, y2 = css_angle_to_svg_coords(angle_deg, size)
    stop_xml = "\n      ".join(
        f'<stop offset="{s["offset"]}" stop-color="{s["color"]}"/>' for s in stops
    )
    return (
        f'    <linearGradient id="{grad_id}" gradientUnits="userSpaceOnUse" '
        f'x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">\n'
        f'      {stop_xml}\n'
        f'    </linearGradient>'
    )


def shadow_filter_defs(filt_id: str, shadow: dict, opacity: float):
    return (
        f'    <filter id="{filt_id}" x="-20%" y="-20%" width="140%" height="140%">\n'
        f'      <feDropShadow dx="{shadow["dx"]}" dy="{shadow["dy"]}" '
        f'stdDeviation="{shadow["stdDeviation"]}" '
        f'flood-color="{shadow["color"]}" flood-opacity="{opacity}"/>\n'
        f'    </filter>'
    )


def mark_group(rear_d: str, front_d: str, fill: str, rear_op: float, scale: float = 1.0, filter_id: str = None):
    attrs = []
    if abs(scale - 1.0) > 1e-6:
        offset = 512.0 * (1.0 - scale)
        attrs.append(f'transform="translate({offset:.2f},{offset:.2f}) scale({scale:.4f})"')
    if filter_id:
        attrs.append(f'filter="url(#{filter_id})"')
    attr_str = (" " + " ".join(attrs)) if attrs else ""
    return (
        f'  <g id="swell-mark"{attr_str}>\n'
        f'    <path id="ribbon-rear" d="{rear_d}" fill="{fill}" fill-opacity="{rear_op}"/>\n'
        f'    <path id="ribbon-front" d="{front_d}" fill="{fill}"/>\n'
        f'  </g>'
    )


def build_icon_svg(rear_d, front_d, shared, ch_tok, rounded=True, adaptive_scale=False):
    g = shared["geometry"]
    ch = ch_tok["channel"]
    rx = g["cornerRadius"] if rounded else 0
    scale = g["adaptiveForegroundScale"] if adaptive_scale else 1.0
    gdef = gradient_defs(f"bg-{ch}", ch_tok["gradient"]["stops"], ch_tok["gradient"]["angleDegrees"])
    fdef = shadow_filter_defs(f"sh-{ch}", shared["shadow"], ch_tok["shadowOpacity"])
    mg = mark_group(rear_d, front_d, ch_tok["markFill"], g["rearRibbonOpacity"], scale=scale, filter_id=f"sh-{ch}")
    rect = f'  <rect width="1024" height="1024" rx="{rx}" ry="{rx}" fill="url(#bg-{ch})"/>' if rx else f'  <rect width="1024" height="1024" fill="url(#bg-{ch})"/>'
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">\n'
        f'  <defs>\n{gdef}\n{fdef}\n  </defs>\n'
        f'{rect}\n'
        f'{mg}\n'
        f'</svg>\n'
    )


def build_adaptive_fg_svg(rear_d, front_d, shared, ch_tok, monochrome=False):
    g = shared["geometry"]
    ch = ch_tok["channel"]
    scale = g["adaptiveForegroundScale"]
    if monochrome:
        mg = mark_group(rear_d, front_d, "#000000", g["rearRibbonOpacity"], scale=scale, filter_id=None)
        return (
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">\n'
            f'{mg}\n'
            f'</svg>\n'
        )
    fdef = shadow_filter_defs(f"sh-{ch}", shared["shadow"], ch_tok["shadowOpacity"])
    mg = mark_group(rear_d, front_d, ch_tok["markFill"], g["rearRibbonOpacity"], scale=scale, filter_id=f"sh-{ch}")
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">\n'
        f'  <defs>\n{fdef}\n  </defs>\n'
        f'{mg}\n'
        f'</svg>\n'
    )


def build_adaptive_bg_svg(ch_tok):
    ch = ch_tok["channel"]
    gdef = gradient_defs(f"bg-{ch}", ch_tok["gradient"]["stops"], ch_tok["gradient"]["angleDegrees"])
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="1024" height="1024">\n'
        f'  <defs>\n{gdef}\n  </defs>\n'
        f'  <rect width="1024" height="1024" fill="url(#bg-{ch})"/>\n'
        f'</svg>\n'
    )


def build_lockup_svg(rear_d, front_d, shared, ch_tok, layout="horizontal", dark=False):
    g = shared["geometry"]
    ch = ch_tok["channel"]
    text_fill = shared["neutrals"]["cream"] if dark else shared["neutrals"]["charcoal"]
    gdef = gradient_defs(f"bg-{ch}-l", ch_tok["gradient"]["stops"], ch_tok["gradient"]["angleDegrees"])
    fdef = shadow_filter_defs(f"sh-{ch}-l", shared["shadow"], ch_tok["shadowOpacity"])
    mg = mark_group(rear_d, front_d, ch_tok["markFill"], g["rearRibbonOpacity"], scale=1.0, filter_id=f"sh-{ch}-l")

    if layout == "horizontal":
        w, h = 1120, 320
        icon_size = 224
        ix, iy = 48, (h - icon_size) / 2
        s = icon_size / 1024.0
        wm = load_wordmark_fragment(text_fill, height_target=176, x=ix + icon_size + 52, y=(h - 176) / 2, anchor="start")
    else:
        w, h = 560, 560
        icon_size = 264
        ix, iy = (w - icon_size) / 2, 56
        s = icon_size / 1024.0
        wm = load_wordmark_fragment(text_fill, height_target=144, x=w / 2, y=iy + icon_size + 40, anchor="middle")

    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}">\n'
        f'  <defs>\n{gdef}\n{fdef}\n  </defs>\n'
        f'  <g transform="translate({ix:.2f},{iy:.2f}) scale({s:.6f})">\n'
        f'    <rect width="1024" height="1024" rx="{g["cornerRadius"]}" ry="{g["cornerRadius"]}" fill="url(#bg-{ch}-l)"/>\n'
        f'{mg}\n'
        f'  </g>\n'
        f'  {wm}\n'
        f'</svg>\n'
    )


def parse_svg_path_commands(d: str):
    """Parse M, C, Z commands from canonical Bezier SVG path string."""
    tokens = re.findall(r"[MCZ]|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?", d)
    cmds = []
    i = 0
    while i < len(tokens):
        tok = tokens[i]
        if tok == "M":
            cmds.append(("M", float(tokens[i + 1]), float(tokens[i + 2])))
            i += 3
        elif tok == "C":
            cmds.append(("C", float(tokens[i + 1]), float(tokens[i + 2]),
                         float(tokens[i + 3]), float(tokens[i + 4]),
                         float(tokens[i + 5]), float(tokens[i + 6])))
            i += 7
        elif tok == "Z":
            cmds.append(("Z",))
            i += 1
        else:
            i += 1
    return cmds


def trace_rounded_rect(ctx, x, y, w, h, r):
    if r <= 0:
        ctx.rectangle(x, y, w, h)
        return
    r = min(r, w / 2, h / 2)
    ctx.new_sub_path()
    ctx.arc(x + w - r, y + r, r, -math.pi / 2, 0)
    ctx.arc(x + w - r, y + h - r, r, 0, math.pi / 2)
    ctx.arc(x + r, y + h - r, r, math.pi / 2, math.pi)
    ctx.arc(x + r, y + r, r, math.pi, 3 * math.pi / 2)
    ctx.close_path()


def trace_cmds(ctx, cmds):
    ctx.new_path()
    for c in cmds:
        if c[0] == "M":
            ctx.move_to(c[1], c[2])
        elif c[0] == "C":
            ctx.curve_to(c[1], c[2], c[3], c[4], c[5], c[6])
        elif c[0] == "Z":
            ctx.close_path()


def render_icon_pil(rear_cmds, front_cmds, shared, ch_tok, size=1024, rounded=True,
                    adaptive_scale=False, bg=True, monochrome=False):
    import cairocffi as cairo
    import numpy as np
    from PIL import Image, ImageFilter

    g = shared["geometry"]
    render_sz = 1024  # Always render at canonical resolution, then Lanczos downsample for razor-sharp AA
    scale = g["adaptiveForegroundScale"] if adaptive_scale else 1.0
    rear_op = g["rearRibbonOpacity"]

    def surface_to_pil(surf):
        buf = np.frombuffer(surf.get_data(), dtype=np.uint8).reshape((render_sz, render_sz, 4)).copy()
        # Cairo ARGB32 (little-endian BGRA premultiplied) -> straight RGBA
        a = buf[:, :, 3:4].astype(np.float32) / 255.0
        rgb = buf[:, :, [2, 1, 0]].astype(np.float32)
        safe_a = np.where(a > 1e-6, a, 1.0)
        straight_rgb = np.clip(rgb / safe_a, 0, 255).astype(np.uint8)
        out = np.concatenate([straight_rgb, buf[:, :, 3:4]], axis=2)
        return Image.fromarray(out, "RGBA")

    # Background layer
    if bg:
        surf_bg = cairo.ImageSurface(cairo.FORMAT_ARGB32, render_sz, render_sz)
        ctx = cairo.Context(surf_bg)
        x1, y1, x2, y2 = css_angle_to_svg_coords(ch_tok["gradient"]["angleDegrees"], render_sz)
        pat = cairo.LinearGradient(x1, y1, x2, y2)
        for s in ch_tok["gradient"]["stops"]:
            off = float(s["offset"].rstrip("%")) / 100.0
            r, gr, b = hex_to_rgb01(s["color"])
            pat.add_color_stop_rgba(off, r, gr, b, 1.0)
        rx = g["cornerRadius"] if rounded else 0
        trace_rounded_rect(ctx, 0, 0, render_sz, render_sz, rx)
        ctx.set_source(pat)
        ctx.fill()
        base_img = surface_to_pil(surf_bg)
    else:
        base_img = Image.new("RGBA", (render_sz, render_sz), (0, 0, 0, 0))

    # Foreground layer
    if not (bg and rear_cmds is None and front_cmds is None):
        surf_fg = cairo.ImageSurface(cairo.FORMAT_ARGB32, render_sz, render_sz)
        ctx = cairo.Context(surf_fg)
        if abs(scale - 1.0) > 1e-6:
            off = 512.0 * (1.0 - scale)
            ctx.translate(off, off)
            ctx.scale(scale, scale)

        fr, fg_c, fb = (0.0, 0.0, 0.0) if monochrome else hex_to_rgb01(ch_tok["markFill"])
        trace_cmds(ctx, rear_cmds)
        ctx.set_source_rgba(fr, fg_c, fb, rear_op)
        ctx.fill()

        trace_cmds(ctx, front_cmds)
        ctx.set_source_rgba(fr, fg_c, fb, 1.0)
        ctx.fill()
        fg_img = surface_to_pil(surf_fg)

        if not monochrome:
            sh = shared["shadow"]
            sh_op = ch_tok["shadowOpacity"]
            alpha = fg_img.split()[3]
            shadow_alpha = alpha.point(lambda p: int(p * sh_op))
            shadow_layer = Image.new("RGBA", (render_sz, render_sz), (0, 0, 0, 0))
            shadow_layer.putalpha(shadow_alpha)
            shadow_shifted = Image.new("RGBA", (render_sz, render_sz), (0, 0, 0, 0))
            shadow_shifted.paste(shadow_layer, (int(sh["dx"]), int(sh["dy"])))
            shadow_blurred = shadow_shifted.filter(ImageFilter.GaussianBlur(radius=float(sh["stdDeviation"])))
            if bg and rounded:
                # Clip shadow inside rounded rect
                mask = base_img.split()[3]
                clipped = Image.new("RGBA", (render_sz, render_sz), (0, 0, 0, 0))
                clipped.paste(shadow_blurred, (0, 0), mask)
                shadow_blurred = clipped
            base_img = Image.alpha_composite(base_img, shadow_blurred)

        base_img = Image.alpha_composite(base_img, fg_img)

    if size != render_sz:
        return base_img.resize((size, size), Image.Resampling.LANCZOS)
    return base_img


def write_android_xmls(out_dir: Path, ch: str):
    anydpi = out_dir / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@drawable/ic_launcher_background"/>\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n'
        '    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n'
        '</adaptive-icon>\n'
    )
    (anydpi / "ic_launcher.xml").write_text(xml, encoding="utf-8")
    (anydpi / "ic_launcher_round.xml").write_text(xml, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description="Derive all Swell brand assets.")
    parser.add_argument("--svg-only", action="store_true", help="Skip PNG/ICO raster generation.")
    parser.add_argument("--import-svg", type=Path, help="Import canonical ribbon paths from an exported SVG.")
    args = parser.parse_args()

    shared = json.loads((ROOT / "shared" / "shared-tokens.json").read_text(encoding="utf-8"))
    if args.import_svg:
        import_external_svg(args.import_svg, shared["geometry"]["rearRibbonOpacity"])

    rear_d, front_d = load_canonical_paths()
    channels = ["stable", "preview", "dev"]

    can_raster = not args.svg_only
    if can_raster:
        try:
            import cairocffi  # noqa: F401
            from PIL import Image  # noqa: F401
        except ImportError:
            print("WARN: cairocffi/Pillow not installed; running in --svg-only mode.", file=sys.stderr)
            can_raster = False

    rear_cmds = parse_svg_path_commands(rear_d) if can_raster else None
    front_cmds = parse_svg_path_commands(front_d) if can_raster else None

    svg_count = 0
    derived_count = 0

    for ch in channels:
        ch_dir = ROOT / ch
        ch_tok = json.loads((ch_dir / "tokens.json").read_text(encoding="utf-8"))

        # 7 canonical channel SVGs (matching fetch-brand parity)
        files = {
            f"swell-icon-{ch}.svg": build_icon_svg(rear_d, front_d, shared, ch_tok, rounded=True, adaptive_scale=False),
            f"swell-icon-{ch}-maskable.svg": build_icon_svg(rear_d, front_d, shared, ch_tok, rounded=False, adaptive_scale=True),
            f"swell-adaptive-{ch}-foreground.svg": build_adaptive_fg_svg(rear_d, front_d, shared, ch_tok, monochrome=False),
            f"swell-adaptive-{ch}-background.svg": build_adaptive_bg_svg(ch_tok),
            f"swell-adaptive-{ch}-monochrome.svg": build_adaptive_fg_svg(rear_d, front_d, shared, ch_tok, monochrome=True),
            f"swell-lockup-{ch}-horizontal.svg": build_lockup_svg(rear_d, front_d, shared, ch_tok, layout="horizontal", dark=False),
            f"swell-lockup-{ch}-stacked.svg": build_lockup_svg(rear_d, front_d, shared, ch_tok, layout="stacked", dark=False),
        }
        for name, content in files.items():
            (ch_dir / name).write_text(content, encoding="utf-8")
            svg_count += 1

        # Derived dark lockups & square SVG
        lockup_dir = ROOT / "derived" / "lockups" / ch
        lockup_dir.mkdir(parents=True, exist_ok=True)
        (lockup_dir / f"swell-lockup-{ch}-horizontal-dark.svg").write_text(
            build_lockup_svg(rear_d, front_d, shared, ch_tok, layout="horizontal", dark=True), encoding="utf-8"
        )
        (lockup_dir / f"swell-lockup-{ch}-stacked-dark.svg").write_text(
            build_lockup_svg(rear_d, front_d, shared, ch_tok, layout="stacked", dark=True), encoding="utf-8"
        )
        pwa_dir = ROOT / "derived" / "pwa" / ch
        pwa_dir.mkdir(parents=True, exist_ok=True)
        (pwa_dir / f"swell-icon-{ch}-square.svg").write_text(
            build_icon_svg(rear_d, front_d, shared, ch_tok, rounded=False, adaptive_scale=False), encoding="utf-8"
        )
        derived_count += 3

        # Android adaptive XMLs
        and_dir = ROOT / "derived" / "android" / ch
        write_android_xmls(and_dir, ch)
        derived_count += 2

        if can_raster:
            # Render master images once per channel
            img_rounded_1024 = render_icon_pil(rear_cmds, front_cmds, shared, ch_tok, 1024, rounded=True, adaptive_scale=False)
            img_maskable_1024 = render_icon_pil(rear_cmds, front_cmds, shared, ch_tok, 1024, rounded=False, adaptive_scale=True)
            img_fg_432 = render_icon_pil(rear_cmds, front_cmds, shared, ch_tok, 432, rounded=False, adaptive_scale=True, bg=False)
            img_bg_432 = render_icon_pil(None, None, shared, ch_tok, 432, rounded=False, adaptive_scale=False, bg=True)
            img_mono_432 = render_icon_pil(rear_cmds, front_cmds, shared, ch_tok, 432, rounded=False, adaptive_scale=True, bg=False, monochrome=True)

            from PIL import Image
            # Android mipmaps
            for bucket, px in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]:
                bdir = and_dir / f"mipmap-{bucket}"
                bdir.mkdir(parents=True, exist_ok=True)
                img_rounded_1024.resize((px, px), Image.Resampling.LANCZOS).save(bdir / "ic_launcher.png")
                derived_count += 1

            # Android adaptive drawable layers (432px = xxxhdpi 108dp)
            ddir = and_dir / "drawable-xxxhdpi"
            ddir.mkdir(parents=True, exist_ok=True)
            img_fg_432.save(ddir / "ic_launcher_foreground.png")
            img_bg_432.save(ddir / "ic_launcher_background.png")
            img_mono_432.save(ddir / "ic_launcher_monochrome.png")
            img_rounded_1024.resize((512, 512), Image.Resampling.LANCZOS).save(and_dir / "play-store-512.png")
            derived_count += 4

            # PWA / Web rasters
            for px in (192, 512):
                img_rounded_1024.resize((px, px), Image.Resampling.LANCZOS).save(pwa_dir / f"icon-{px}.png")
                img_maskable_1024.resize((px, px), Image.Resampling.LANCZOS).save(pwa_dir / f"icon-maskable-{px}.png")
                derived_count += 2
            img_rounded_1024.resize((180, 180), Image.Resampling.LANCZOS).save(pwa_dir / "apple-touch-icon-180.png")
            fav32 = img_rounded_1024.resize((32, 32), Image.Resampling.LANCZOS)
            fav16 = img_rounded_1024.resize((16, 16), Image.Resampling.LANCZOS)
            fav32.save(pwa_dir / "favicon-32.png")
            fav16.save(pwa_dir / "favicon-16.png")
            img_rounded_1024.resize((64, 64), Image.Resampling.LANCZOS).save(
                pwa_dir / "favicon.ico", format="ICO", sizes=[(16, 16), (32, 32), (48, 48)]
            )
            derived_count += 4

    print(f"Derived {svg_count} channel SVGs and {derived_count} platform assets.")


if __name__ == "__main__":
    main()
