---
paths:
  - "app/src/main/kotlin/org/iloni/audio/dsp/**"
  - "app/src/main/kotlin/org/iloni/audio/service/**"
  - "app/src/main/kotlin/org/iloni/audio/visualizer/**"
  - "app/src/main/kotlin/org/iloni/audio/autoeq/**"
---

# Audio processing

`docs/spec.md`, "Processing", has the whole design, `docs/dsp-reference.md` how AOSP's effect works, and `docs/hardware-probes.md` what the devices do. These are the rules that break sound, or the license, when forgotten.

## The platform

- Only `android.media.audiofx.DynamicsProcessing` and `Visualizer`, apart from the two bare effects in `DynamicsProcessingEffects`, which process nothing. No `MediaProjection`, no native DSP
  engine, no root (ADR 0001).
- The order of the stages is fixed: input gain, pre-EQ, MBC, post-EQ, limiter. Each module has one place in it.
- **Never turn an EQ or MBC band off with `enabled`.** A disabled `MbcBand` keeps its post-gain, and a disabled pre-EQ band applies the input gain twice. Cover the whole spectrum
  with enabled bands, up to half the sample rate, and make those that should do nothing neutral. An MBC band never goes above half the rate, which Android 16 does not check. `FftBins` has the
  limits, also for a rate that is only a guess.
- **Set `preferredFrameDuration` to 40 ms,** for blocks of 2048 samples. The default of 10 ms makes bins of about 90 Hz.
- **Create the effect again when the output's sample rate changes.** It does not follow by itself, and `PROPERTY_OUTPUT_SAMPLE_RATE` does not tell the current rate.
  Call `EffectController.outputChanged()` on every change of output, and treat a rate as a guess unless it was measured.
- **The number of bands is fixed when the effect is created.** Another one means releasing it and creating it again.
- Snap band edges to FFT bins, and keep every band at least one bin wide.
- MBC and the limiter measure RMS, not peaks. Only the headroom in the input gain prevents clipping.
- On AIDL, a value out of range is changed without an error. Compare what was set with what reads back.
- A device can accept more bands than it processes. Go by what was probed on it, and show in Diagnostics what is missing.

## Structure

- State is immutable. One controller owns the effects and applies the difference; nothing else creates or changes one.
- `ProcessingSettings` holds what the user set, and `plan()` fits it to an output and a device. Never write a snapped or capped value back into the settings.
- `EffectController` blocks while it talks to the audio server. Keep it off the main thread, and skip settings that are out of date.
- `Processor` is the only caller of `EffectController`, and `ActiveProfile` decides what it applies. Whatever else should change the sound goes through one of its inputs.
- `Processing` turns the service on and off. Nothing else starts it, as Android refuses most starts from the background and each has to be caught and shown (ADR 0002).
- Never try something out on a player's session: a constructor that throws leaves an effect behind that nobody can release.
- **Never set up an engine that runs, and never leave a handle where another app has an effect.** Either can make a player some 30 dB louder. Look first (`isHeldByOther`), restore the volume where that came too late, and never raise
  our priority to win.
- Math (bins, filler bands, headroom, interpolation) is plain Kotlin with unit tests, and needs no device.
- Say in the name or the type what a number is: `Db`, `Hz`, `Ms`.
- What a `dumpsys` output looks like differs by device and Android version. A parser returns nothing for what it does not know.
- **Never run `dumpsys media.audio_flinger` without `android.permission.DUMP`.** The audio server remembers a refusal until it restarts, so granting the permission afterwards would not help.
- The visualizer runs only while its screen is visible, and only with the microphone permission.

## Clean room

- Never copy or port GPL code. AOSP's `DPFrequency.cpp` and the `DynamicsProcessing` wrapper (Apache-2.0) may be read; name them where
  something relies on them.
- A constant found by measuring says on which device and Android version, without serial numbers or Bluetooth addresses.
