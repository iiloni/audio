# 0001: Architecture and platform

- Status: accepted
- Date: 2026-12-28

## Context

Swell replaces a closed-source equalizer app on two devices with different audio stacks: a foldable phone on Android 17 and a tablet
that stays on Android 16. It has to process other apps' sound without root, and one person with a few agents builds it.

## Decisions

### Android 14 to 17

`minSdk` 34, `targetSdk` 37, `compileSdk` 37.2. Both devices are above 34, and stopping there spares the app older rules for foreground
services, Bluetooth and notifications. Targeting 37 takes on Android 17's rules for background audio and large screens from the start,
rather than after the design depends on their absence.

### Only the platform's effects

All processing uses `DynamicsProcessing`, and the spectrum comes from `Visualizer`.

- Capturing playback with `MediaProjection` and playing it back processed adds delay, asks for consent again and again, and fails for apps
  that forbid capture.
- An engine of our own would need that capture, or root.
- Two bare `AudioEffect`s, which process nothing, protect the ears when another app has an effect on the same player: one looks who has
  control, the other makes the audio server send the volume again. Their constructor is hidden and open to apps ("unsupported"). Without it
  the app still works, but cannot go on by itself.
- The price: the stages and their order are Android's, each device limits the number of bands, and dynamics go by RMS. `docs/spec.md`
  designs around these, and hardware probes come before the features that depend on them.

### One module

Everything is in `:app`, separated by packages (`docs/rules/app.md`). Modules would cost build configuration now, for a build that takes
less than a minute. Split one off when build times demand it; the packages' dependencies are kept such that `dsp` could be the first.

### Dependencies wired by hand

`AppContainer` creates what lives as long as the process, and classes take what they need in their constructor. There is no Hilt.

- The app has a handful of long-lived objects and a few entry points, which a container of some dozens of lines covers.
- Hilt adds a Gradle plugin that has to keep up with each Android Gradle Plugin release, on top of KSP and AGP's built-in Kotlin.
- Constructor injection is the same either way. If the container becomes hard to follow, moving to a framework touches it and the entry
  points, and not the classes.

### A clean room under MIT

Swell is MIT-licensed. The apps closest to it are GPL-3.0, so their code may not be copied or ported. AOSP (Apache-2.0) may be read to learn
how the platform's effects behave, and AutoEq's data (MIT) is bundled with attribution. `AGENTS.md`, "Clean room", has the rules.

### Two flavors

`dev` and `stable`, without a preview channel: there is one release track and hardly any other users. They have separate application IDs, so both
can be installed. Swell Dev is told apart by the light blue of the owner's other dev builds, in its icon, while the app
itself uses Material 3 Expressive with dynamic color, or the same green in both.

## Consequences

- Whether the design works is known only once the probes have run on both devices (Milestone 0). Where one disproves an assumption, the
  spec and this record change first.
- Libraries that v1 is known to need are on the classpath already, to show that they build together with AGP 9.5 and KSP. One that turns out
  not to be needed should go.
