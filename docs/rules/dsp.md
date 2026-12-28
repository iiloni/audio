---
paths:
  - "app/src/main/kotlin/org/iloni/audio/dsp/**"
  - "app/src/main/kotlin/org/iloni/audio/service/**"
  - "app/src/main/kotlin/org/iloni/audio/visualizer/**"
  - "app/src/main/kotlin/org/iloni/audio/autoeq/**"
---

# Audio processing

`docs/spec.md`, "Processing", has the whole design. These are the rules that break sound, or the license, when forgotten.

## The platform

- Only `android.media.audiofx.DynamicsProcessing` and `Visualizer`. No `MediaProjection`, no native DSP engine, no root (ADR 0001).
- The order of the stages is fixed: input gain, pre-EQ, MBC, post-EQ, limiter. Each module has one place in it.
- **A disabled `MbcBand` mutes its range.** Cover the whole spectrum with enabled bands, and make those in between neutral.
- **The number of bands is fixed when the effect is created.** Another one means releasing it and creating it again.
- Snap band edges to FFT bins, and keep every band at least one bin wide.
- MBC and the limiter measure RMS, not peaks. Only the headroom in the input gain prevents clipping.
- A device can accept more bands than it processes. Go by what was probed on it, and show in Diagnostics what is missing.

## Structure

- State is immutable. One controller owns the effects and applies the difference; nothing else creates or changes one.
- Math (bins, filler bands, headroom, interpolation) is plain Kotlin with unit tests, and needs no device.
- Say in the name or the type what a number is: `Db`, `Hz`, `Ms`.
- What a `dumpsys` output looks like differs by device and Android version. A parser returns nothing for what it does not know.
- The visualizer runs only while its screen is visible, and only with the microphone permission.

## Clean room

- Never copy or port GPL code. AOSP's `DPFrequency.cpp` and the `DynamicsProcessing` wrapper (Apache-2.0) may be read; name them where
  something relies on them.
- A constant found by measuring says on which device and Android version, without serial numbers or Bluetooth addresses.
