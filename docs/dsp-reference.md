# How AOSP's DynamicsProcessing works

What the platform's effect does, read from its source, for whoever writes the `dsp` package. It is about AOSP: a device's vendor can change
all of it, and what the two target devices really do goes in `docs/hardware-probes.md`.

- **Read** says that the code does it. **Inferred** marks a conclusion that nobody has measured yet.
- Only AOSP was read (Apache-2.0), and nothing was copied from it. No GPL source was opened.

## Sources

| Short name | File | Revision |
| --- | --- | --- |
| `DPFrequency` | `frameworks/av`, `media/libeffects/dynamicsproc/dsp/DPFrequency.cpp` | `android-17.0.0_r2`, `android-16.0.0_r4` |
| `DPBase` | the same directory, `DPBase.cpp` and `DPBase.h` | the same, and equal in both |
| `RDsp` | the same directory, `RDsp.h` | the same, and equal in both |
| Legacy effect | `frameworks/av`, `media/libeffects/dynamicsproc/EffectDynamicsProcessing.cpp` | the same |
| AIDL effect | Android 17: `hardware/interfaces`, `audio/aidl/default/dynamicProcessing/`. Android 16: `frameworks/av`, `media/libeffects/dynamicsproc/aidl/` | the same |
| AIDL conversion | `frameworks/av`, `media/libaudiohal/impl/effectsAidlConversion/AidlConversionDynamicsProcessing.cpp` | the same |
| Java API | `frameworks/base`, `media/java/android/media/audiofx/DynamicsProcessing.java` | the same |
| Effect chains | `frameworks/av`, `services/audioflinger/Effects.cpp` | `android-17.0.0_r2`, and `android-16.0.0_r4` where named |
| Visualizer | `frameworks/av`, `media/libeffects/visualizer/EffectVisualizer.cpp`, and `VisualizerContext.cpp` of the AIDL one | both |
| Visualizer, AIDL | Android 17: `hardware/interfaces`, `audio/aidl/default/visualizer/VisualizerContext.cpp`. Android 16: `frameworks/av`, `media/libeffects/visualizer/aidl/` | the same |
| Output latency | `frameworks/av`, `services/audioflinger/Threads.cpp`, and `media/libaudiohal/impl/StreamHalAidl.cpp` | the same |
| Bluetooth output, legacy | `packages/modules/Bluetooth`, `system/audio_bluetooth_hw/stream_apis.cc` | the same |
| Bluetooth output, AIDL | `hardware/interfaces`, `audio/aidl/default/bluetooth/StreamBluetooth.cpp` | the same |
| Headphones' delay report | `packages/modules/Bluetooth`, `system/btif/src/btif_av.cc`, and `system/audio_hal_interface/aidl/a2dp/` | `android-17.0.0_r2` |
| Visualizer's FFT | `frameworks/base`, `media/jni/audioeffect/Visualizer.cpp` (`doFft`), and `system/media`, `audio_utils/fixedfft.cpp` | the same tags, and equal in both |

The tag `android-17.0.0_r2` is commit `358ba8a2ab5c` of `frameworks/av`, and `android-16.0.0_r4` is `22fd1c5d895e`.

**Two implementations, one engine.** The legacy effect (`libdynproc.so`) and the AIDL one share the DSP code of `DPFrequency`, apart from formatting, and the
same implementation UUID. They differ in how parameters reach it. Differences between Android 16 and 17 are named below; all else is the same in both.

## Blocks and bins

- **Block size** (legacy `DP_configureVariant`, AIDL `dpSetFreqDomainVariant_l`): `preferredFrameDuration * sampleRate / 1000`, cut to an integer and, unless it is a power of
  two, raised to the next. The least is 8 and the most 16384 (`DPFrequency::configure`).
- **Overlap** is always half a block. There is one variant: `VARIANT_FAVOR_TIME_RESOLUTION` configures no engine of its own.
- **Window:** a Hann window, of which the square root is applied before the FFT and again after the inverse one (`DPFrequency::configure`, `RDsp`).
- **Bin width** is `sampleRate / blockSize`, and gains and envelopes are updated once every half block.

| `preferredFrameDuration` | Rate | Block | Bin width | Update every |
| --- | --- | --- | --- | --- |
| 10 ms, the Java default | 48 kHz | 512 | 93.8 Hz | 5.3 ms |
| 10 ms | 44.1 kHz | 512 | 86.1 Hz | 5.8 ms |
| 40 ms | 48 kHz | 2048 | 23.4 Hz | 21.3 ms |
| 40 ms | 44.1 kHz | 2048 | 21.5 Hz | 23.2 ms |
| 80 ms | 48 kHz | 4096 | 11.7 Hz | 42.7 ms |

The spec's 2048 samples therefore need a duration over 21.3 ms at 48 kHz and over 23.2 ms at 44.1 kHz, and at most 42.6 ms. The default of 10 ms is far too coarse for bass.
Longer blocks also delay the sound by about one block (inferred) and smear transients.

- **A cutoff becomes a bin** by `binStop = floor(0.5 + cutoffHz * blockSize / sampleRate)`, the nearest one (`computeBinStartStop`). A band has all bins from the one after the previous
  band's `binStop` through its own, so **the bin of an edge belongs to the lower band**. The first band starts at bin 0.
- **A band narrower than a bin is not silent: it does nothing.** Its start is then after its stop, so its loop has no bins and the neighbor has the sound. The same goes for bands whose
  cutoffs do not rise.
- **Above the last cutoff** nothing is applied: neither a band's gain nor, with the pre-EQ enabled, the input gain, since both are only written into the bins that bands cover. So the last
  band has to reach half the sample rate.
- Android 17 limits `binStop` to the Nyquist bin. It also refuses a cutoff above 24 kHz, or above half the sample rate where that is more. Android 16 has neither check, and a cutoff beyond
  Nyquist makes the MBC loop run past the half spectrum. **Use half the sample rate, and never more, as the last cutoff.**

### A new sample rate does not move the bins

Bins are computed when the engine is configured and when a band changes. When AudioFlinger moves a session to an output with another rate, it sends the new configuration. The legacy
effect stores it and calls `DPFrequency::reset`, which is empty; the AIDL one stores it in `setCommon`. **Neither configures the engine again** (read), so it goes on with the block size and
rate it was created with, also for bands that are changed later.

Inferred: an edge at 4000 Hz set up at 48 kHz lies at 3682 Hz once the output runs at 44.1 kHz, and attack and release are off by the same 9 %. An app has to create the effect
again whenever the rate of its output changes. The hardware test app's probe `rate` tests this.

### What a wrong idea of the rate does

An app sends cutoffs in Hz, and the effect turns them into bins with its own rate. So if the effect is new and only the app is wrong about the rate, an edge stays at its frequency and is
rounded once more, by at most half a bin. The 8 % above need an old effect. Two things still go wrong:

- **Computed for 44.1 kHz at a real 48 kHz,** two edges that are one bin apart can round to the same one, and the band between them does nothing. The other way round this cannot happen, since the
  bins of 48 kHz are the wider ones.
- **A last cutoff of 24 kHz at a real 44.1 kHz** is above half the rate, with the effects named above on Android 16.

`FftBins` therefore uses the bins of 48 kHz and stays below 22.05 kHz as long as the rate is uncertain.

### Where to read the rate

| Source | What it is | Needs |
| --- | --- | --- |
| `AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE` | The rate of the **primary** output, whatever is connected (`AudioSystem::getPrimaryOutputSamplingRate`) | Nothing |
| `AudioTrack.getNativeOutputSampleRate(STREAM_MUSIC)` | The rate of an output on the devices that media goes to now (`AudioPolicyManager::getOutput`). With several outputs there, a player's own may be another one, as a comment in the code warns | Nothing |
| `Visualizer.getSamplingRate()` on session 0 | The rate of the mix | The microphone permission |

Read in `android-17.0.0_r2`: `AudioManager.java`, `android_media_AudioTrack.cpp`, `AudioPolicyManager.cpp`. The second one is not measured on a device yet, so the app takes it as a guess.

**An effect that is created before its player has a track** waits in an "orphan" chain and is set up for 48 kHz (`AudioFlinger::createOrphanEffect_l`, `EffectCallback::sampleRate`, in `android-16.0.0_r4`).
When the track comes, it moves to the real output and, like any other, keeps its bins (inferred). It has to be created again then.

## One session, several effects

Read in `Effects.cpp` and `AudioEffect.cpp`, `android-16.0.0_r4`.

- Two `DynamicsProcessing` objects on one session share **one engine**. The one with the higher priority, and the newest among equals, controls it; the others get errors. So release an effect before creating
  its successor.
- `hasControl()` turns false when another app takes over, and also when the audio server has died. When that app lets go, control comes back **with that app's values**, and `hasControl()` is true
  again. So remember that it was lost (`setControlStatusListener`) and create a new effect.
- **An effect outlives its app.** When Android ends the process, the effect stays on the player's session and goes on, and the next `DynamicsProcessing` there is a second handle on it.
- **Any handle keeps the engine, on or off, with the values it has.** So an effect of ours that merely stays attached keeps another app's processing going after that app has let go.
- Session 0 needs `MODIFY_AUDIO_SETTINGS` (`AudioFlinger::createEffect`). A player's session needs no permission.
- **A constructor that throws leaks.** The Java constructor attaches the effect first and sets it up after. If the setup is refused, there is no object to release, and the native effect stays until it is garbage
  collected. So nothing is tried out on a player's session: `findEffectLimits` uses new sessions of its own.

### Setting up an engine that runs makes the player loud

The constructor of `DynamicsProcessing` always sets the engine up, whoever's it is. A new setup makes the engine forget the volume, which it applies itself, and the audio server sends that only when it changes
(read: `EffectChain::setVolume_l`, and in both effects the setup makes a new `DPFrequency`; the AIDL one does so only if the layout differs). The player is at full level from then on.

Measured with probe `other` on the emulator with Android 16 and the legacy effect, on 2026-12-28. The other app is a second process of ours that lowers the sound by 6 dB, at the highest priority unless
noted. Levels are compared with the tone alone, at volume step 5 of 15:

| What happens | Level after |
| --- | --- |
| The other app releases its effect, we never tried, then create ours | -1 dB, as set |
| Our refused constructor stays behind, the other app releases its effect or is killed, then we create ours | **+32 dB**, until the volume changes |
| Our refused constructor stays behind, and the other app replaces its own effect | **+27 dB**, the same |
| The other app has our priority, and we create ours | **+32 dB**, the same |
| We only look, and the other app replaces its effect in that moment. Provoked: looks every 2 ms, up to 1500 replacements | **+27 dB** in 3 of 9 runs, the same |
| Ours runs, and the other app creates its effect | **+27 dB**, the same. At step 2 it was +42 dB |

What the app does about it (`DynamicsProcessingEffects`, `EffectController`), measured in the same way:

- **It looks before it sets anything up.** A bare `AudioEffect` at the lowest priority attaches without a setup, has control only if nobody else is there, and can be released. Its constructor is
  hidden, but open to apps. This also takes off what a dead app has left behind. Such an engine refuses the first look and takes the second one.
- **While another app is there, ours is not.** It looks every 2 seconds while something plays, for a moment each time, and goes on when the session was free twice in a row. Nothing else tries a held
  session again. Never louder than the tone alone: whether the other app released its effect, was killed, only turned it off, replaced it six times, or had our own priority. Turned off, its effect
  still holds the session.
- **A look can collide with a replacement,** as it keeps the engine for that moment. The bare effect is then told that it has got control, and the volume is restored as below. With the app looking
  every 2 ms, it was never loud in 4500 replacements.
- **When ours is taken over,** it is released at once, and another effect is started on the session for a moment, as the audio server sends the volume again whenever one starts
  (`EffectChain::process_l`). The player was loud for a few buffers. The meter keeps its peaks for 0.57 s and showed the burst for 0.53 s, so it cannot say how many. **This burst cannot be prevented
  from our side.**
- A player that was paused at the takeover was not loud when it went on: pausing changes the volume, so it is sent again.
- **Another app can come in between the look and the setup.** Of 10 tries to create both at the same time, 2 were loud for a few buffers and none stayed so: ours is taken off and the volume restored.
- What a refused constructor leaves behind is taken off by an explicit garbage collection, but only once the function that called it has returned.

Not measured: all of this on the Fold 7, whose effect is an AIDL one of Samsung's, and with a real equalizer. With Bluetooth's absolute volume the headphones apply the volume, so there should be
little for the engine to forget (inferred).

## Input gain, pre-EQ and post-EQ

- Input gain and pre-EQ gain are multiplied into one factor for each bin, always applied (`updateParameters`, `processFirstStages`).
- `setInputGainbyChannel(channel, dB)` sets one channel, and `setInputGainAllChannelsTo(dB)` calls it for each (Java API). Nothing links the channels, so it serves for balance.
- **A disabled band** in the pre-EQ applies the input gain **twice**; in the post-EQ it is neutral. To make a band neutral, leave it enabled at 0 dB.
- Gains are steps from bin to bin, without smoothing, and take effect with the next block without a ramp. The overlapping windows blend them over half a block.

## MBC

For each band and half block (`processFirstStages`):

1. **Detector:** the root of the summed power of the band's bins, times two for the mirrored half and divided by block size and the window's RMS. This is the **RMS** of the band's sound in dB
   below full scale. A sine at a peak of -24 dBFS reads -27. Pre-gain is included.
2. **Envelope:** one pole, `theta = exp(-1 / (seconds * blocksPerSecond))`, with the attack time while the level rises and the release time while it falls. It moves once per half
   block, so an attack of a quarter of that time or less is as good as instant. It has a floor of -120 dB.
3. **Gain,** from the envelope:
   - above `threshold + knee / 2`: `(1 / ratio - 1) * (level - threshold)`
   - within the knee: a quadratic passage between the two
   - below the noise gate, and not in either range above: `-(expanderRatio - 1) * (gate - level)`
   - otherwise none
4. **Post-gain** is added, and the result multiplies the band's bins.

**Pre-gain only moves the detector** (read, and measured on an Android 16 emulator). It counts in the measured level but is never applied to the sound, unlike what its name and the documentation suggest. Makeup gain is post-gain's job.

### Neutral values

Threshold, knee and noise gate do nothing at **ratio 1 and expander ratio 1**, whatever they are. A neutral band is: enabled, ratio 1, expander ratio 1, knee 0, post-gain 0 dB. The spec's threshold of 0 dB
and gate of -200 dB are safe on top of that, and a pre-gain of 0 keeps the detector honest.

### A disabled band is not silent

**The DSP never reads an MBC band's `enabled` flag** (read, and measured on an Android 16 emulator; it is copied in `updateParameters` and not used). A disabled band goes on compressing with its own values, post-gain included. Both the rule "a
disabled `MbcBand` mutes its range" and the idea of switching a band off with it are wrong for AOSP: set it to neutral values instead. The flag of the whole **stage** works: a disabled MBC stage is skipped.

The bins above the last band's cutoff are not muted either. They pass unchanged, like those a stage without bands would leave alone. Covering the whole spectrum with bands is still sound, as it makes edges explicit.

## Limiter

- It has the same detector and envelope, over the whole spectrum and after the post-EQ. Above the threshold the gain is `(1 / ratio - 1) * (level - threshold)`, and post-gain is always added.
- **It measures RMS, a block at a time,** so it lets peaks through: a sine exactly at its threshold peaks 3 dB above it, and music by far more.
- Channels with the same `linkGroup` share the strongest reduction of the group.
- Its `enabled` flag works. When it is disabled, its post-gain is not applied either.

## Volume

The effect declares that it controls the volume (`EFFECT_FLAG_VOLUME_CTRL`). While it is enabled, AudioFlinger applies no stream volume before the session's chain and hands it to the effect, which applies it as the
**output gain, after the limiter** (`processLastStages`).

So thresholds see the sound at full scale at **every** volume, on the speaker too and not only with Bluetooth's absolute volume. This holds for an effect on a session (read), not for one on session 0, whose mix has the volume in it already. It also means that sound measured after the effect is
quieter by the volume, and is zero at volume 0.

## Band limits and checks

| | Legacy | AIDL |
| --- | --- | --- |
| Most bands per stage | No check | 128, for pre-EQ, MBC and post-EQ alike |
| Values out of range | Taken as they are | Clamped to the range by the AIDL conversion, without an error |
| Gains and thresholds | Any | -200 to 200 dB |
| Ratios | Any | 1 to 50 |
| Attack and release | Any | 0 to 60,000 ms |
| Knee | Any | 0 to 100 dB |
| `preferredFrameDuration` | Any | 1 to 1000 ms |
| Cutoff, Android 17 | Refused above 24 kHz or half the rate | The same |

- 127 points for an AutoEq curve fit both. The 32 bands reported for "some AIDL HALs" are not in AOSP; only a vendor's effect could have such a limit.
- **Compare what was asked for with what is read back.** On AIDL a value can be changed without an error.
- In AOSP's `main` of March 2025, the AIDL conversion for `setPreEq…`, `setMbc…` and `setPostEq…` reads the stage's `inUse` as its `enabled` flag, so a stage that is in use cannot be disabled that way. Both revisions above
  have it fixed, but a device may ship older code.
- The number of bands, the stages in use and the frame duration belong to the engine's architecture. The Java API sets it only in the constructor, so a change needs a new effect.
- Java's own defaults are not neutral: an `Mbc` made without bands has thresholds of -45 dB (at ratio 1) and a `Limiter` a threshold of -2 dB at ratio 10. Set every value.

## Where a Visualizer taps

- In a session's chain, an effect that asks for the last place goes behind those that ask for the first (`getInsertIndex_l`). The Visualizer asks for the **first** and DynamicsProcessing for the **last**, so **a Visualizer on the same session always sees the
  sound before the effect**, whichever was created first (read, and measured on an Android 16 emulator).
- One on **session 0** sees the mix of the output, after all effects on sessions and after the volume. With an effect on session 0 itself, it is before that one.
- `getMeasurementPeakRms` averages the last 25 buffers, about half a second at 960 frames. It is computed in floating point and reads far below -96 dB; exactly -96.00 stands for silence.
- `getFft` and `getWaveForm` have 8 bits. On session 0 they lose quiet sound at a low volume, unless the scaling is `NORMALIZED`, which hides the level.
- **`getFft` is no measure of the level** (read, and simulated with its arithmetic). It is the waveform of `getWaveForm` after an FFT in 16-bit integers, whose values are then halved, each on its
  own, until they fit 8 bits. Tones at 0, -3, -6, -9 and -12 dBFS all read between about 90 and 180, those at 0 and -12 both about 128, and one at -50 dBFS reads 0. An FFT of `getWaveForm` in
  floating point keeps the differences, so the app has its own (`CaptureAnalyzer`).

### What delay it allows for

A `Visualizer` gives what is **heard** now and not what is mixed now, as far as the output tells its latency.

- `getWaveForm` returns the samples from that latency ago, less the time since the last buffer (read, the same in the legacy effect and the AIDL one). It holds 65,536 samples, about 1.4 s, and takes up to 3 s of latency.
- The latency is `latency_l()` of the playback thread (`EffectModule::configure_l`): what the audio HAL reports for the stream, and what waits in the fast mixer's pipe where there is one.
- **With Bluetooth (A2DP) that is what the headphones report,** with AVDTP's delay report. What a HAL does without one differs (read):

| | Legacy | AIDL |
| --- | --- | --- |
| Headphones report 51 to 999 ms | That | That |
| They report less or nothing | The stream's buffer and 200 ms | What they report. With nothing, the output's nominal latency, about 10 ms |
| The Bluetooth stack gives no answer | The same | 200 ms |

- **What is left is what nobody reports,** so the spectrum is ahead of the sound by as much (inferred). Headphones that report nothing on AIDL would show that most. The Fold 7 has AIDL effects, but its vendor's Bluetooth HAL, and what the Momentum 4 reports to it, have not been looked at.
- **It is told the latency only when an effect is added to or removed from its chain,** and never again (read). A HAL may know the headphones' delay only once sound plays: AOSP's AIDL one starts with the nominal latency. So a `Visualizer` that was
  opened before the music may allow for less than one opened after it (inferred).
- **An app cannot learn more than that.** `AudioTrack.getLatency()` and `AudioManager.getOutputLatency()` are hidden, and `BluetoothA2dp.getCodecStatus()` is a system API. The public `AudioTrack.getTimestamp()` is only about the app's own
  track, and rests on the same report, which would then count twice. So the app adds nothing by itself, and the user sets the rest by ear (`heldBack`).

## What this changed in the spec

| The spec said | Finding |
| --- | --- |
| 3.4: a disabled `MbcBand` mutes its range | It does not. It keeps processing. Neutral means ratio 1 and post-gain 0. |
| 3.4: a range narrower than one bin would be silent | It would do nothing. Snapping to bins stays right. |
| 3.4: about 21 to 24 Hz wide bins for 2048 samples | Right, but only with a `preferredFrameDuration` of about 25 to 42 ms. The default gives 86 to 94 Hz. |
| 3.4: live changes of everything but the number of bands | Right, and a new output rate needs a new effect as well. |
| 1: thresholds mean the same at every volume thanks to absolute volume | They do on any output, since the effect applies the volume last. |
| 3.6: where the Visualizer taps | Before the effect on its session, after it on session 0. |
| 3.6: `getFft` for the spectrum | It loses the level of loud sound. The app works the spectrum out from `getWaveForm`. |
| 3.3: 32 pre-EQ bands under some AIDL HALs | Not in AOSP, which takes 128. |

The spec and `docs/rules/dsp.md` have been corrected accordingly. What the devices have confirmed so far is in [hardware-probes.md](hardware-probes.md); the new output rate is not among
it yet.
