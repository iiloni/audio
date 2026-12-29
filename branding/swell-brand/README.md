# `swell-brand`

Deterministic brand source package for **Swell** (`iiloni/swell`), built with 1:1 structural parity to `fetch-brand` and `dial-brand`.

## Directory Structure

```text
swell-brand/
├── README.md
├── package-manifest.json       # SHA-256 checksums for every file
├── swell-brand-tokens.json     # Root index (icon & brand-mark tokens only)
├── shared/
│   ├── shared-tokens.json      # Neutrals, geometry constants, shadow, typography
│   ├── swell-mark-canonical.svg# Master Dual Ribbons geometry (single source of truth)
│   ├── swell-mark-mono.svg     # Monochrome mark source
│   └── swell-wordmark-text.svg # Editable Manrope ExtraBold 800 wordmark
├── stable/                     # Studio Emerald — 7 channel SVGs + tokens.json
├── preview/                    # Suite Preview Violet-Indigo — 7 channel SVGs + tokens.json
├── dev/                        # Suite Dev Light Blue — 7 channel SVGs + tokens.json
├── derived/
│   ├── android/<channel>/      # Adaptive XMLs, drawable-xxxhdpi layers, mipmaps, Play Store 512
│   ├── pwa/<channel>/          # Square SVG, 192/512 + maskable PNGs, apple-touch-icon, favicon.ico
│   └── lockups/<channel>/      # Dark-surface horizontal & stacked lockup SVGs
├── specs/
│   └── BRAND-SPEC.md           # Full icon & mark specification
├── tools/
│   ├── derive-assets.py        # Mechanical SVG/PNG/XML/ICO generator (+ --import-svg)
│   ├── outline-wordmark.py     # fontTools Manrope-ExtraBold -> outlined SVG <path>
│   └── validate-and-proofs.py  # Invariance, safe-zone, centering-circle checks + proofs + manifest
└── validation/
    ├── proof-sheet-channels.png
    ├── proof-sheet-lockups.png
    └── validation-report.json
```

## Quick Commands

```bash
# Re-derive all SVGs and PNG/ICO/XML assets
python3 tools/derive-assets.py

# SVG-only mode (Python stdlib only, no cairocffi/Pillow needed)
python3 tools/derive-assets.py --svg-only

# Optional: swap in an exact SVG exported from swell-brand-pass2.html
python3 tools/derive-assets.py --import-svg ~/Downloads/swell-foreground.svg

# Optional: bake permanent Manrope ExtraBold 800 wordmark outlines (requires fonttools)
python3 tools/outline-wordmark.py --font /path/to/Manrope-ExtraBold.ttf
python3 tools/derive-assets.py

# Validate geometry, regenerate proof sheets, and update SHA-256 manifest
python3 tools/validate-and-proofs.py
```
