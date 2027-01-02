---
paths:
  - "app/src/**"
  - "branding/**"
---

# The app and its screens

## Packages

One job each, all under `org.iloni.swell`.

| Package | What belongs there |
| --- | --- |
| `dsp` | The immutable model of all processing and its math, in plain Kotlin, and the one controller that applies it to `DynamicsProcessing` |
| `service` | The foreground service, its notification, the quick settings tile, and finding audio sessions |
| `routing` | Which output is connected (Bluetooth, wired, Android Auto) and which profile that selects |
| `data` | Room and DataStore behind repository interfaces, and the JSON backup |
| `autoeq` | The bundled AutoEq catalog, its search, the import of `GraphicEQ:` files, and reading pasted band values |
| `visualizer` | Capturing and smoothing the spectrum |
| `updates` | Finding, downloading and verifying new versions of the app. The only package that uses the network |
| `ui` | Screens and components, with the theme in `ui.theme` |
| `diagnostics` | The event log, what the device was found to support, and the debug bundle |

`dsp` and the math in `visualizer` import nothing from the other packages, and `ui` never touches an audio effect itself.

## Wiring

- `AppContainer` creates what lives as long as the process, by hand (ADR 0001). A class takes what it needs in its constructor.
  Only Android's entry points (the application, activities, services, receivers, tiles) reach the container.
- Create members lazily: the system can start the process for a broadcast alone.
- **Change a profile's settings from the screen through `ProfileEditor`,** which is heard at once and stores the last step only. What applies them follows `ProfileEditor.library`, and not the
  repository's, which has a change only once it is stored.
- **The Shared EQ is one for all profiles.** `ProfileLibrary.withSharedEq` puts it into the settings of each, and `ProcessingSettings.own` is what a profile stores. Compare and store profiles by that.

## Routing

- The active profile in `ProfileRepository` is the only truth. `Router` selects a profile there, as the user does by hand, and nothing else keeps a second one.
- Whatever is assumed about cars is in `CarRecognition.kt` alone. None of it has been tested in a car yet, so log what a new assumption is based on.
- `EventLog` holds device names and addresses, in memory only. Never write an entry to logcat, and remove what `LogEvent` marks as personal before one leaves the app.

## Updates

- Read ADR 0004 before changing them: a mistake can lock every installed app out of later updates, or let a foreign file in.
- Nothing but `HttpUpdateClient` goes online, and only to a `ReleaseAddress`. A new request belongs in the ADR, the spec, the README and the text on the Updates page.
- The network permission is only in `src/stable`. `updates` never touches `service` or `dsp`: an update must leave the processing's setting as it is.
- Swell Dev shows none of it, so devDebug has "Swell updates demo" in the launcher, with an invented release.

## The user's data

- `UserDatabase` is never dropped or recreated. A new version needs a migration, its exported schema in `app/schemas`, and its part in `UserDatabaseMigrationTest`.
- A profile's settings are one JSON document with its version, in the format that backups have too (`SettingsJson.kt`). **The format of a version never changes once it has shipped.** What
  changes it, such as a new module, a new app setting or a tighter limit in `dsp`, adds a `FormatUpgrade`, which gives old documents a value that leaves their sound as it was.
  It needs no migration.
- A backup is untrusted. Whatever is read from one is checked before anything is stored.
- Bluetooth addresses are personal. Keep them in `BluetoothAddress`, which does not print them, and never log its `value` or a message of the JSON library, which quotes its input. Tests use invented ones.

## Screens

- Strings live in resources. Design for touch first: targets of at least 48 dp, primary controls at the bottom, edge-to-edge with
  window insets handled.
- Colors, type, shapes and motion come from `MaterialTheme` inside `SwellTheme`: Material 3 Expressive, with dynamic color on by
  default or Swell's own scheme (`SwellColors.kt`). No raw colors in a screen and no design system of our own.
- `SwellApp` holds the place in the app, and `AppShell` puts the navigation and the profile button around it. A destination is a
  `DestinationScaffold`, which has no title, and `MainActivity` gives it to `SwellApp` with what it works on. A page inside a destination is a `PageScaffold`.
- The status bar and the floating toolbar lie over the content. What scrolls takes the padding that the scaffold gives it inside of the scrolling, as `ScrollingColumn` does, and never around it.
  A test that taps something further down uses its click action, as the toolbar can cover it. `openCard()` in the tests of Tune does so.
- Compose's tests settle after every step, and so miss what goes wrong between laying out and composing. For what moves, draw every frame, as `OpenCardTest` does.
- Chips or buttons that can need several lines are a `WrappingRow` (`ui/WrappingRow.kt`), and never a `FlowRow` of their own: its gaps look the same in both directions.
- **A card in Tune explains nothing on itself.** The line below its title always is what the module is set to, such as "Off" or "Above -6 dB". What the module and its controls do goes in the card's `help`,
  which a button beside the title opens. Only warnings, errors and current values stay on the card.
- **A card in Tune is a `ModuleCard`, one layout node in the list and open.** `OpenCard` holds how far it is on the way, which only layout and drawing may read, or everything is composed again in every frame.
  `TuneLayout` places it. Its height in the list is an intrinsic one, so nothing in a heading or a warning may be a `SubcomposeLayout`, such as `BoxWithConstraints`.
  What is composed and what is laid out must agree on which card is open, so a layout takes that from its composition and never reads `OpenCard.module` itself.
- The frame that composes the controls of an opening card is slow. What moves from that frame on uses `SteadyClock`, or it skips a part of its way.
- A ripple jumps to the middle when its surface changes size. What is tapped and then grows or shrinks draws it on one that keeps its size, as `HeadingText` does.
- The controls of a card are one `ControlColumns`, which chooses the number of columns. What needs the whole width has `Modifier.wholeLine()`. Controls are disabled while `fold.isBypassed`.
- Nothing may move below a finger: what comes, goes or grows because of a value, such as a warning, goes through `steady()`. Every value is a `ValueSlider` or `ValueSliderRow`, with its buttons for steps.
- A `RuntimeShader` only draws on a hardware canvas. In Robolectric that takes native graphics and `robolectric.pixelCopyRenderMode` set to `hardware`, as in `SoundstageViewTest`, which then draws it for real.
- To keep something from touch and screen readers, a layout must not place it. A `Modifier.layout` that does not place leaves it where it was.
- Rows of settings are a `RowGroup` (`ui/Rows.kt`). What the user changes is stored through `rememberStoring()`, which says so if storage refuses it.
- Whatever Diagnostics tells about an app, a device or a profile goes through `Names`, or it ends up in the debug bundle.
- `MainActivity` handles changes of size itself and is recreated for others, so keep what the user would miss in `rememberSaveable`.
- Never lock the orientation or the aspect ratio: Android 17 ignores both on large screens. Lay out by window size.
- Public composables take a `modifier: Modifier = Modifier` parameter, and state is hoisted.

## Copywriting

- Clear first, then short: a newcomer should know what a control does and what tapping it will do. Cut filler and repetition.
- Keep what matters: clipping and loudness warnings, what the app cannot know (such as Dolby Atmos), why a permission is needed, what gets deleted or replaced, and why something failed with what to do next.
- Use one word for one concept: `profile`, `connection` (assigned to a profile), `output` (currently playing), `range` (Band Dynamics), `processing`, and `bypass`. Keep real audio terms (`threshold`, `ratio`, `attack`, `release`, `knee`) with a plain hint where helpful.
- Sentence case, plain calm English. No exclamation marks, "please", marketing, or em dashes strung through sentences.
- Buttons name the action. TalkBack labels state what the element is or does, without "button" or "tap to".
- Keep strings concise enough for large font sizes and narrow windows, and keep placeholders, plurals, and escapes intact.

## The brand

- It is the name, the launcher, notification and quick settings tile icons, and the emerald that `SwellColors.kt` was computed from. Its colors themselves go into no screen and no role of the theme.
- `primary` is green in that scheme. What has to be told apart from it, such as the graph's ranges, takes `tertiary`, and a problem `error`.
- `branding/make_drawables.py` makes `ic_notification`, which the quick settings tile has too, and all of `ic_launcher_*` from the brand package. Change them there (`branding/README.md`): `check` compares them.

## Swell Dev

- The light blue marks the dev build in all of the owner's apps. It belongs to the launcher icon in `src/dev/res` alone, and never replaces the theme's colors.
- Whatever only the dev flavor has goes in `src/dev`, so that Swell does not ship it.

## Tests

- Test a screen through its composable and plain state. `./scripts/dev.sh test` runs the dev flavor's.
- In Robolectric, a dialog's window with a text field in it never becomes idle. Make its content a composable of its own, and test that.
- Robolectric has no audio effects. Keep what needs them behind an interface, and test the math without Android.
