---
paths:
  - "app/src/**"
---

# The app and its screens

## Packages

One job each, all under `org.iloni.audio`. Those still empty hold a `.gitkeep`, which goes with their first file.

| Package | What belongs there |
| --- | --- |
| `dsp` | The immutable model of all processing and its math, in plain Kotlin, and the one controller that applies it to `DynamicsProcessing` |
| `service` | The foreground service, its notification, the quick settings tile, and finding audio sessions |
| `routing` | Which output is connected (Bluetooth, wired, Android Auto) and which profile that selects |
| `data` | Room and DataStore behind repository interfaces, and the JSON backup |
| `autoeq` | The bundled AutoEq catalog, its search, and the import of `GraphicEQ:` files |
| `visualizer` | Capturing and smoothing the spectrum |
| `ui` | Screens and components, with the theme in `ui.theme` |
| `diagnostics` | The event log, what the device was found to support, and the debug bundle |

`dsp` and the math in `visualizer` import nothing from the other packages, and `ui` never touches an audio effect itself.

## Wiring

- `AppContainer` creates what lives as long as the process, by hand (ADR 0001). A class takes what it needs in its constructor.
  Only Android's entry points (the application, activities, services, receivers, tiles) reach the container.
- Create members lazily: the system can start the process for a broadcast alone.

## Screens

- Strings live in resources. Design for touch first: targets of at least 48 dp, primary controls at the bottom, edge-to-edge with
  window insets handled.
- Colors, type, shapes and motion come from `MaterialTheme` inside `AudioTheme`: Material 3 Expressive, with dynamic color on by
  default. No raw colors in a screen and no design system of our own.
- `AudioApp` holds the place in the app, and `AppShell` puts the navigation and the profile pill around it. A destination is a
  `DestinationScaffold`, which has its title and the dev badge, and replaces its `PlaceholderScreen` in `AudioApp`.
- `MainActivity` handles changes of size itself and is recreated for others, so keep what the user would miss in `rememberSaveable`.
- Never lock the orientation or the aspect ratio: Android 17 ignores both on large screens. Lay out by window size.
- Public composables take a `modifier: Modifier = Modifier` parameter, and state is hoisted.

## Audio Dev

- The light blue (`dev_*` in `res/values/colors.xml`) marks the dev build in all of the owner's apps. It belongs to the launcher
  icon in `src/dev/res` and to `DevBadge` alone, and never replaces the theme's colors.
- Whatever only the dev flavor has goes in `src/dev`, so that Audio does not ship it.

## Tests

- Test a screen through its composable and plain state. `./scripts/dev.sh test` runs the dev flavor's.
- Robolectric has no audio effects. Keep what needs them behind an interface, and test the math without Android.
