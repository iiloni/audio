# Swell — Brand Source Specification

**Repository:** `iiloni/swell`  
**Display Name:** `Swell` (titlecase, no tagline)  
**License:** MIT  
**Structural Parity:** `fetch-brand` (`stable/`, `preview/`, `dev/` channels + `shared/`, `specs/`, `tools/`, `validation/`, `derived/`)  
**Token Scope:** Icon & brand-mark tokens only. In-app UI surfaces and accents are driven by **Android Material 3 Expressive** (Dynamic Color), so non-icon UI palette tokens are intentionally omitted.

---

## 1. Color Tokens (Icon & Brand Mark Only)

### Channel Gradients (`145°` linear, `0% → 55% → 100%`)

| Channel | Palette | 0% | 55% | 100% | Shadow Opacity | Suite Shared? |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`stable`** | Studio Emerald | `#52D17C` | `#269E52` | `#146633` | `0.24` | No (Swell) |
| **`preview`** | Violet-Indigo | `#8C68FF` | `#6044CF` | `#3B2AA6` | `0.26` | Yes (all apps) |
| **`dev`** | Light Blue | `#9AD6FA` | `#69B3F4` | `#3C86EC` | `0.20` | Yes (all apps) |

### Neutrals
* **Cream (mark fill / dark-surface wordmark):** `#FFF9F0`
* **Charcoal (light-surface wordmark):** `#292B2D`

---

## 2. Canonical Icon Geometry (`Dual Ribbons`)

* **Canvas:** `1024 × 1024`
* **Launcher Container:** Rounded square (`rx = 228`)
* **Construction:** Two closed, variable-width cubic Bézier ribbons generated from 72 sampled points via Catmull-Rom interpolation with smooth rounded caps.
* **Scale:** Bounding-box normalized to `590px` at `1.00×`, scaled to **`1.18×`** (`696.2px` / `68.0%` of canvas width), dead-centered at `(512, 512)`.
* **Tilt:** **`-12°`**
* **Rear Ribbon Opacity:** **`78%`** (`0.78`)
* **Drop Shadow:** `dx = 0`, `dy = 18`, `stdDeviation = 22`, `#000000` (opacity per channel above).
* **Centering Circle:** **Never rendered** in any SVG output (enforced by `tools/validate-and-proofs.py`).
* **Android Adaptive Safe Zone:** Foreground and monochrome layers are scaled to **`0.82×`** so all ribbon geometry clears the `61.1%` (`66/108`, radius `312.89px`) circular safe zone.

> **Swapping in a custom Pass 2 SVG:** If you prefer the exact Bézier coordinates exported from `swell-brand-pass2.html`, run:
> ```bash
> python3 tools/derive-assets.py --import-svg ~/Downloads/swell-foreground.svg
> python3 tools/validate-and-proofs.py
> ```

---

## 3. Typography & Wordmark

* **Wordmark:** `Swell` (titlecase, no tagline)
* **Font:** `Manrope` **ExtraBold 800**
* **Tracking:** `-0.03em`
* **Lockups:** Horizontal (`1120 × 320`) and Stacked (`560 × 560`), Charcoal `#292B2D` for light surfaces and Cream `#FFF9F0` for dark surfaces (`derived/lockups/`).
* **Outlining:** Editable `<text>` is stored in `shared/swell-wordmark-text.svg`. To bake permanent outlined paths:
  ```bash
  python3 tools/outline-wordmark.py --font /path/to/Manrope-ExtraBold.ttf
  python3 tools/derive-assets.py
  python3 tools/validate-and-proofs.py
  ```

---

## 4. Android Integration (`derived/android/<channel>/`)

Copy the matching channel folder (`stable` → `src/release/res`, `preview` → `src/preview/res`, `dev` → `src/debug/res`):
* `mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml` (includes `<monochrome>` for Material You themed icons)
* `drawable-xxxhdpi/ic_launcher_foreground.png`, `ic_launcher_background.png`, `ic_launcher_monochrome.png` (`432 × 432` = `108dp` @ `xxxhdpi`)
* `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`
* `play-store-512.png`
