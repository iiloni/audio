# The brand

The name is **Swell**, and **Swell Dev** for the development version. `swell-brand/` is the package it came in, unchanged.

**The app takes three things from it:** the name, the icons of the launcher, of notifications and of the quick settings tile, and one color to start from. The interface is Material 3 Expressive, in the wallpaper's colors or, if
the user chooses Swell's, in a scheme that was computed from the emerald `#269E52`. That one is in `SwellColors.kt`, in both Swell and Swell Dev. No other color of the brand, and
none of these values themselves, go into the interface or the theme.

| From the package | Where it is used |
| --- | --- |
| `stable/`, emerald | Swell's launcher icon (`app/src/main/res`), the icon in the repository's README, and the seed of `SwellColors.kt` |
| `dev/`, light blue, as in the owner's other apps | Swell Dev's launcher icon (`app/src/dev/res`) |
| `shared/`, `specs/`, `tools/` | The mark that both are made from, its specification, and what makes the package's own files |
| `preview/`, violet | Nowhere: this app has no preview channel |
| The lockups and the wordmark | Nowhere. Their text needs the font Manrope ExtraBold, which is not here |

Left out of the package are its `derived/` files (PNGs and web icons, which the app has no use for), its proofs and their checksums. Where its documents name
other source sets for the icons, this page is right.

## The drawables

After a change to the package, make them again with:

```bash
python3 -I branding/make_drawables.py
```

It needs only Python, and `./scripts/dev.sh check` fails if the committed ones differ from what it makes.

| Drawable | What it is |
| --- | --- |
| `ic_launcher_background` | The channel's gradient |
| `ic_launcher_mark` | The two ribbons with their exact paths, at 85% of the package's size, for both flavors. Also the layer for themed icons |
| `ic_launcher_shadow` | The soft shadow below them, which a vector drawable cannot have. An image of 216 pixels is enough for something this blurred |
| `ic_launcher_foreground` | The shadow, as strong as the channel has it, with the ribbons on top |
| `ic_notification` | The small icon of both flavors' notifications, which the status bar shows, and the icon of their quick settings tile. The two ribbons at 24 dp, on fewer points |

**The mark is smaller than in the package's launcher layers**, which the owner decided on 2026-12-29: there it nearly touches the edge of a round icon. `MARK_SIZE` in the
script has the size, for the ribbons and their shadow alike. The package's files stay as they came.

**The notification icon differs from the mark in two ways**, as a status bar draws it at 16 dp or so. The rear ribbon is as opaque as the front one, because Android takes only the
alpha and a paler ribbon looks switched off. And the ribbons are 1 dp further apart, or the gap between them blurs shut.
The quick settings tile draws the same icon a little larger, at 20 dp or so, and in one color for each of its states, so it needs none of its own.

`minSdk` is 34, so every device takes the adaptive icon, and there are no icons for older versions of Android.
