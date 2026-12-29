# What the target devices really do

Measured on the two target devices with the hardware test app, "Audio probes" in Audio Dev, on 2026-12-28 (since renamed to "Swell probes" in Swell Dev). What AOSP's source says is in
[dsp-reference.md](dsp-reference.md); this page says how much of it holds on the devices.

**The tests are not finished.** The owner let the milestones go ahead without the rest, which is listed under [Still open](#still-open). Check that
list before you rely on something that is not in a table here.

| Word | Meaning |
| --- | --- |
| **Confirmed** | Measured, and it matches the prediction |
| **Provisional** | The effect clearly works, but the numbers are not reliable yet |
| **Open** | Not tested on that device |

## In short

| Question | Galaxy Z Fold 7, Android 17 (API 37) | Galaxy Tab S8+, Android 16 (API 36) |
| --- | --- | --- |
| Effect implementation | AIDL | Legacy, over HIDL |
| Pre-EQ and post-EQ at 10, 32, 64 and 127 bands | Process, provisional | Confirmed |
| MBC at 3, 5, 8, 16 and 32 bands | Processes, provisional | Confirmed |
| MBC compresses as its ratio predicts | Provisional | Confirmed |
| Live changes of threshold, ratio, cutoff and gain | Work, provisional | Confirmed |
| A disabled MBC band | Not silent, and applies its post-gain | The same |
| Limiter | Provisional | Confirmed |
| Input gain | All channels: works. By channel: open | Both confirmed |
| Spotify announces its session to a manifest receiver | Yes | Yes |
| Effect on Spotify's session, changed from the background | Works, by ear | Open |
| `mediaPlayback` service for 10 minutes, screen off | Kept control of the effect | Open |
| The speaker, session 0, the car | Open | Open |

All levels were measured over Bluetooth (A2DP) on the Momentum 4, with the test app's own tones and `preferredFrameDuration` at 40 ms.

## Method

- The test app plays a sine at a peak of -24 dBFS, which is -27 dB RMS, and reads its level with a `Visualizer` on session 0. Each run first checks with a known input gain that this point
  sees the effect.
- A second `Visualizer`, on the tone's own session, never saw the effect on either device. This confirms where the two tap: **before the effect on its session, after it on session 0.**
- At media volume 0 nothing can be measured after the effect, as session 0 comes after the volume.

## Tab S8+

The mix ran at 48 kHz, and session and mix had the same level at all frequencies, levels and channels tested. Nothing drifted.

- **EQ and MBC bands:** a band raised by 12 dB measured 11.93 to 12.00 dB, at the first, middle and last band and at every band count above. The band left at 0 dB measured 0.00.
- **MBC:** at ratio 4 and thresholds from -20 to -60 dB, the reduction matched the prediction (-24.74 dB at -60). Ratio 2 and a cutoff moved live matched too. Bands next to a compressing one did not change.
- **A disabled MBC band** passed the sound at neutral values, and with a post-gain of -12 dB it lowered it by 12.00 dB.
- **MBC pre-gain** at -12 dB did not change the sound of a neutral band.
- **Limiter:** threshold -40 dB at ratio 10 gave -11.69 dB, as predicted. Post-gain worked, and disabled it did nothing.
- **Input gain by channel:** -12 dB on the left lowered the left by 12.00 dB and the right by 0.00.

One first reading was 13 dB too high, probably because another player was still sounding (inferred). The five after it were exact.

## Fold 7

The mix ran at 44.1 kHz. **After the effect, something raised the tone by about 12 dB,** by a different amount at each frequency, and drifted by up to 3 dB within a run. The cause is unknown. Dolby Atmos is the suspect, as
Samsung may keep that setting for each output, but this is **not confirmed**. The runs also used an older build, which compared all frequencies with one reference and so took in the whole drift. So these numbers show
that a stage works, not how exactly:

| Test | Expected | Measured |
| --- | --- | --- |
| Pre-EQ and post-EQ band raised, 10 to 127 bands | 12 dB | 8.1 to 13.2 dB |
| MBC band's post-gain raised, 3 to 32 bands | 12 dB | 4.5 to 17.5 dB |
| Neutral MBC bands | 0 dB | 0.8 to 1.0 dB |
| MBC, ratio 4, threshold -40 dB | -9.7 dB | -9.0 dB |
| MBC, ratio 4, threshold -60 dB | -24.7 dB | -24.2 dB |
| Disabled MBC band, neutral | 0 dB | 1.8 dB |
| Disabled MBC band, post-gain -12 dB | -12 dB | -10.7 dB |
| Limiter, threshold -40 dB, ratio 10 | -11.7 dB | -11.8 dB |

- **Limits:** the system log names a maximum of 128 bands, and creating an effect with 200 is refused with an exception.
- **Values out of range are changed without an error:** a gain of -250 dB reads back as -200, and a ratio of 0.5 as 1. Read back what matters.
- **Visualizer:** capture sizes of 128 to 1024, and at most 20 captures a second. How it really behaves is open (probe `f`).

## Sample rates

| Output | Fold 7 | Tab S8+ |
| --- | --- | --- |
| Speaker | 48 kHz, 960 frames | 48 kHz, 960 frames |
| Momentum 4 | 44.1 kHz, 896 frames | 48 kHz |

- **The same headphones can run at another rate on another device.** On the Fold 7, going from the speaker to them changes the rate. By the source, an effect does not follow such a change; probe `rate` is still to confirm it.
- **`AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE` is not the rate of the current output.** It said 48 kHz on the Fold 7 while the mix ran at 44.1 kHz. `Visualizer.getSamplingRate()` on session 0 gave the real one, but needs the microphone permission.

## Sessions

- Spotify announces its session with `ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION`, and a receiver in the manifest gets it, on both devices.
- **A session does not last.** Spotify closed its session and opened another between a test on the speaker and one on headphones. What triggers it is unknown.
- On the Fold 7, the test app attached an effect to that session from the background and switched between three curves. The owner heard every change, without clicks, gaps or jumps in volume.
- YouTube and YouTube Music were not tested: the owner left them out.

## Foreground service

On the Fold 7, a `mediaPlayback` service kept an effect on Spotify's session for 10 minutes, with the screen off for 56 of its 60 checks:

- Every check, one each 10 seconds, came on time. The effect was enabled and under the app's control, and its gain read back as set. There were no errors.
- The service created the effect again once a minute, on purpose, and that worked with the screen off as well.
- **The speaker was at volume 0,** so this shows that the effect was kept and took its settings, not that the sound changed.

## Still open

| What | Device | Probe | Matters for |
| --- | --- | --- | --- |
| A, B and `path` with Dolby Atmos confirmed off, then `path` with it on | Fold 7 | `a`, `b`, `path` | Exact levels, and what Atmos does to the effect |
| Snapshots of the settings: speaker and headphones, each with Atmos off and on | Fold 7 | `g` | Whether an app can detect Atmos for each output |
| Moving from speaker to Bluetooth | Fold 7 | `rate` | Creating the effect again when the rate changes |
| The speakers | Both | `a`, `b`, `path` | Everything above, which was measured on headphones |
| Input gain by channel | Fold 7 | `b` | Channel balance |
| Visualizer sizes and real rate | Both | `f` | The spectrum |
| A `specialUse` service, the type that the app declares ([ADR 0002](decisions/0002-foreground-service.md)) | Fold 7 | `e` | Processing with the screen off |
| An effect on session 0 | Both | `d` | The legacy mode for players that announce nothing |
| Enhanced detection: the permission through Shizuku and over ADB, whether the app may then read the dump, and how soon a player is found | Both | none, in the app itself | Players that announce nothing |
| An effect on Spotify's session, and the service | Tab S8+ | `d`, `e` | The same as on the Fold 7 |
| The car: Android Auto by cable, Android Auto through a wireless adapter, and plain Bluetooth | Fold 7 | `g`, and the app's event log | Recognizing the car, and how late it appears |
| Wired and Bluetooth headphones both connected, switched in the system's output switcher | Both | none, in the app itself | Whether the profile follows the output that plays |
| Another equalizer on the same player: whether it gets loud when one takes over from the other, and whether Swell goes on by itself. **On the speaker at a low volume, never on headphones** | Fold 7 | `other` (`cases=raw` or `app`), then in the app itself with a real one | What [dsp-reference.md](dsp-reference.md#setting-up-an-engine-that-runs-makes-the-player-loud) has from the emulator only |
| Headphones that drop out briefly, and a call | Both | none, in the app itself | The waiting times in the [spec](spec.md#42-connections) |

Headphones can have an equalizer of their own that Android cannot see. Turn it off in their maker's app, or note it, before anything is judged by ear.
