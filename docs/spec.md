# Audio: product and DSP specification

What Audio is, what v1 contains, and how it processes sound. It is the authority on scope: change it in the same pull request as a decision
that departs from it. Why the foundations are what they are is in [ADR 0001](decisions/0001-architecture.md).

Statements marked **(probe)** are assumptions until Milestone 0 has tested them on both devices. The results go in `docs/hardware-probes.md`, and
this page is then corrected.

## 1. Overview

Audio is a native Android app, without root, that replaces Wavelet for its owner. It matches Wavelet's core modules and adds:

1. Explicit profiles, bound to connections, with a car recognized by its own identity in Android Auto.
2. A real-time spectrum behind the tuning controls.
3. Limiters and compressors for selected frequency ranges.

| Dimension | Decision |
| --- | --- |
| Audience | Personal first, and clean enough for others to build and run. No push for the Play Store. |
| Name | "Audio" is a working name. The final one is a single lowercase verb; name, icon and brand are deferred. |
| License | MIT, clean-room: no GPL code. AOSP (Apache-2.0) may be read, and AutoEq's data (MIT) is bundled. |
| Android | `minSdk` 34, `targetSdk` 37, `compileSdk` 37.2 |
| Channels | `dev` and `stable`, installable side by side. No preview. |
| Processing | `android.media.audiofx.DynamicsProcessing` and `Visualizer` only. No `MediaProjection`, no native engine, no root. |
| Design | Material 3 Expressive, dynamic color on by default |

### Target hardware

- **Phone:** Galaxy Z Fold 7, Android 17 (API 37). A narrow cover screen and a large inner one, 600 dp and wider.
- **Tablet:** Galaxy Tab S8+, Android 16 (API 36), its last major version.
- The two are likely to have different audio effect HALs, the newer AIDL and the older HIDL **(probe)**, so everything is tested on both.
- **Headphones:** Sony WF-1000XM4 and Sennheiser Momentum 4 Wireless, with Bluetooth absolute volume on. Sound then reaches the effects at full
  scale, so a limiter's threshold means the same at every volume.
- **Car:** wired Android Auto mostly, at times a wireless adapter or plain Bluetooth. The car's own equalizer is flat.
- **Sources:** Spotify, YouTube and YouTube Music.
- Samsung's Dolby Atmos may be on. How it interacts is to be probed, and the app points out the conflict.

## 2. Scope

### In v1

| Feature | What it is |
| --- | --- |
| AutoEq | A bundled, searchable offline catalog and the import of Wavelet's `GraphicEQ:` `.txt` files. The app never downloads anything. |
| Graphic EQ | 10 bands an octave apart: 31, 62, 125, 250, 500 Hz, 1, 2, 4, 8, 16 kHz. Presets: Flat, Bass boost, Treble boost, Vocal boost |
| Bass Tuner | A static low shelf (`Natural`): cutoff and gain. Transient and sustain are presets of Band Dynamics instead. |
| Band Dynamics | Limiting or compression of chosen frequency ranges. Presets: Hard limiter, Soft limiter, Bass punch / Transient, Bass rumble / Sustain |
| Limiter | Over the full band, last in the chain: attack, release, ratio, threshold, post-gain, and on or off |
| Headroom | Automatic attenuation against clipping, with a safety margin of -1.0 dB by default and a manual override |
| Channel balance | Attenuation only, 0 to -12 dB per channel, stored per profile |
| Profiles and routing | Standalone profiles, bindings to connections, automatic switching, JSON export and import |
| Visualizer | A smooth filled spectrum with peak hold, behind the graphs |
| Session detection | Works without ADB, and better with Shizuku or ADB |
| Diagnostics | An event log, a debug bundle to copy, and banners for known conflicts |
| Outside the app | A quick settings tile and a minimal notification |

### Not in v1

Parametric EQ, virtualizer, reverb, equal loudness, per-app bypass, a home screen widget, a `CarAppService` screen, and cloud or self-hosted sync.
Do not build these, or prepare for them at a cost.

## 3. Processing

### 3.1 The chain

`DynamicsProcessing` has a fixed order of stages. Each module has one place in it:

| Stage | Module |
| --- | --- |
| 1. Input gain, per channel | Headroom and channel balance |
| 2. Pre-EQ | The AutoEq curve, which flattens the headphone before any dynamics |
| 3. MBC | Band Dynamics |
| 4. Post-EQ | The graphic EQ and Bass Tuner, added together |
| 5. Limiter | The full-band limiter |

Bass Tuner belongs in the post-EQ so that it never competes with Band Dynamics for MBC bands.

### 3.2 Headroom

`input gain = -(maxPositiveGain + safetyMargin) + balance`, per channel, where:

- `maxPositiveGain` is the highest point, and at least 0, of the AutoEq curve, graphic EQ and Bass Tuner added together over frequency.
- `safetyMargin` is 1.0 dB by default.
- `balance` is that channel's attenuation, from 0 to -12 dB.

MBC and the limiter measure the RMS of a block, not true peaks, so neither can be relied on against clipping. Automatic headroom is on by default,
and the manual override says so when it leaves less than the curves need.

### 3.3 AutoEq curves

- A curve has 127 points. A device that takes fewer pre-EQ bands (32 under some AIDL HALs **(probe)**) gets it interpolated at logarithmically spaced
  frequencies, and the app says so with a small badge, such as "32-band mode", in AutoEq and in Diagnostics.
- The catalog is a snapshot made at build time by `tools/autoeq-sync/` from `jaakkopasanen/AutoEq`. It contains **all** measurement rigs and sources. A
  result names its source, and search puts recommended measurements first, so that many entries for one headphone stay readable.
- It ships as a prepopulated Room database with full-text search, together with AutoEq's license and attribution.

### 3.4 Band Dynamics

**The user chooses ranges; the app covers the spectrum.** A disabled `MbcBand` mutes its range instead of passing it on. So for a range of 60 to 150 Hz the
app creates 0–60, 60–150 and 150 Hz upwards, all enabled, and makes the fillers neutral: threshold 0 dB, ratio 1, pre- and post-gain 0 dB, noise gate at
-200 dB **(probe)**.

- **Number of ranges:** any in the data model. The device's probed maximum of MBC bands, less the fillers needed, is the limit. The screen is designed for one to
  three and scrolls for more.
- **Ranges never overlap.** The controls enforce it.
- **Edges are FFT bins.** The effect works on discrete bins, about 21 to 24 Hz wide for a block of 2048 samples, depending on sample rate and
  `preferredFrameDuration` **(probe)**. Every edge snaps to one, and a range is at least one bin wide: narrower ones would be silent.
- **Live changes:** cutoffs, thresholds, ratios and gains change on the running effect. Adding or removing a range changes the number of bands, which
  needs the effect released and created again.
- **Controls:** low and high frequency, threshold and presets. An Advanced section has ratio, attack, release, knee, pre-gain and post-gain.
- **Where MBC does not work,** as reported for some AIDL devices **(probe)**, the module is unavailable, says why, and Diagnostics shows what was found. It never fails
  silently.

### 3.5 Finding sessions

1. **Without ADB, for everyone:** the broadcasts `ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION` and `ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION`. For apps that send
   none, an optional legacy mode attaches to the global mix (session 0) **(probe)**. It is off by default and replaces the players' own sessions rather
   than joining them, as their sound would otherwise be processed twice.
   - Any app can send these broadcasts, so the package in them is only a label, session 0 is refused, and at most 16 sessions are kept.
   - Open sessions are saved until the device restarts, because a player announces each only once and the app's process can end while it plays.
2. **Enhanced, with Shizuku or one ADB command:** a `NotificationListenerService` and `android.permission.DUMP` to read the active sessions from `dumpsys
   media.audio_flinger`. The parser is a module of its own and returns nothing for what it does not recognize, as the format changes between
   versions.

### 3.6 The visualizer

- `Visualizer.getFft()` needs the microphone permission. Without it the graph has no spectrum and offers, quietly, to turn it on.
- **Only in the foreground:** it is created when Tune becomes visible (`ON_RESUME`) and released at once when it does not (`ON_PAUSE`), for the battery and because
  Android shows the microphone indicator meanwhile.
- It is drawn on a Compose `Canvas` behind the EQ and Band Dynamics graphs, with each active range's threshold as a line across it.
- The horizontal axis is logarithmic, 20 Hz to 20 kHz, and the vertical one in dBFS. The curve is smoothed over time and interpolated over the coarse bins at the low end, and
  peaks are held and fall slowly.
- `SCALING_MODE_AS_PLAYED` is the default, as it shows the real level against the thresholds. A setting switches to `SCALING_MODE_NORMALIZED`.
- Whether it taps the sound before or after `DynamicsProcessing` is to be found **(probe)**, and Diagnostics says which.

## 4. Profiles and routing

### 4.1 Profiles

A profile is a complete snapshot of every module: AutoEq reference and curve, graphic EQ, Bass Tuner, Band Dynamics, limiter, headroom and balance. Nothing is
inherited from another profile.

- **Bypass / Off** is built in and cannot be deleted. It turns processing off and leaves the service running.
- **Default** is whichever profile the user chooses for connections the app does not know.

### 4.2 Connections

Profiles and connections are separate, and many connections can be bound to one profile: one car profile can have wired Android Auto, the wireless adapter
and the car's plain Bluetooth.

When several are present, the highest wins:

1. **Android Auto,** as `CarConnection` reports `CONNECTION_TYPE_PROJECTION`, also over a connected headset.
2. **Wired audio,** USB-C or 3.5 mm, through `AudioDeviceCallback`.
3. **Bluetooth,** by address, and by name if there is none.
4. **The speaker.**

**Which car it is:** `CarConnection` says only that something projects, and USB gives generic metadata without a further permission. So when projection starts, the app looks at the
devices connected for `HEADSET` (HFP) and `A2DP`, which needs `BLUETOOTH_CONNECT`. The head unit's Bluetooth address identifies the car, and is the same in plain Bluetooth. HFP can
come one to three seconds after projection **(probe)**, so the app waits briefly and looks again before it settles on "Android Auto — Unknown Car".

**An unknown connection** gets the Default profile, and the profile bar offers to bind it to a profile or to create one for it.

**Choosing a profile by hand** holds until the next change of connection. A switch turns automatic switching off altogether.

### 4.3 Backup

Profiles, bindings and settings are exported to JSON through Android's file picker, all together or one profile to share. The root has an integer
`schemaVersion`. Bindings come along on import, and one whose device is not paired there gets a warning that blocks nothing. Android's own backup is off, as
bindings contain Bluetooth addresses.

## 5. The app

### 5.1 Layout

Three destinations: **Tune**, **Profiles** and **Settings**.

| Width | Navigation | Tune | Profiles |
| --- | --- | --- | --- |
| Compact | Bottom bar | One column | List, then detail |
| 600 dp and wider | Rail | Graph with spectrum on the left, module cards on the right | List on the left; connections and actions on the right |

- **The profile switcher is at the bottom,** in reach of the thumb: a pill with the active profile and the detected output, above the bottom bar or near the foot of the rail. It is never in the
  top bar. It opens a sheet to switch profiles, turn automatic switching on or off, and bind an unknown connection.
- Orientation and aspect ratio are never locked, as Android 17 ignores that on large screens.

### 5.2 Outside the app

- **Quick settings tile:** turns processing on and off. A long press opens the app.
- **Notification** of the foreground service: active profile, detected output, and one action, Bypass or Resume.

### 5.3 Look

Dynamic color is on by default, with a choice of light, dark or system and a neutral fallback. Audio Dev has the owner's shared light blue in its launcher icon and in a
badge, and otherwise looks the same.

### 5.4 Diagnostics

Under Settings:

- The last 50 or so routing and session events, with times
- Active Bluetooth and Android Auto identifiers and audio session IDs
- The HAL, as far as it can be told, and the probed limits of EQ and MBC bands
- The state of Shizuku and ADB
- The visualizer's capture size, and whether it taps before or after the effects
- **Copy debug bundle,** as text or JSON, with addresses and other personal data removed

**Banners** on Tune and Settings, each dismissible, warn of Dolby Atmos, Samsung's UHQ Upscaler, Sound Assistant, and a battery setting other than Unrestricted.

## 6. Technology

Versions are in `gradle/libs.versions.toml`.

- **UI:** Kotlin, Jetpack Compose, Material 3 Expressive, `NavigationSuiteScaffold` and the adaptive pane scaffolds
- **Dependencies:** wired by hand in `AppContainer`, with constructor injection (ADR 0001)
- **Storage:** Room for profiles, bindings and the AutoEq catalog; Preferences DataStore for settings and dismissed banners, and in a file of its own the open sessions
- **JSON:** `kotlinx.serialization`
- **State:** coroutines, `StateFlow` and `SharedFlow`
- **Car:** `androidx.car.app.connection`
- **Privileged access:** Shizuku's official `api` and `provider`
- **Structure:** one `:app` module, with the packages in [rules/app.md](rules/app.md)

## 7. Milestones

0. **Foundations and probes.** The project itself, then a small probe app and an audit of AOSP's `DPFrequency.cpp`, run on both devices over speaker, headphones and Android Auto. Findings go in
   `docs/hardware-probes.md`. The rest waits for them.
1. **Service and sessions.** Foreground service, notification, tile, and both ways of finding sessions.
2. **DSP core and AutoEq.** The immutable model, its math and controller with unit tests, `tools/autoeq-sync/`, search and import.
3. **Profiles and routing.** Storage, bindings, car recognition, automatic switching, backup.
4. **Interface.** The adaptive screens, the visualizer, Diagnostics and banners.

Milestone 0 has to answer:

1. How many pre-EQ and MBC bands each device really processes, tested by ear: a HAL can accept more than it applies.
2. Whether MBC compresses at all on the phone, and whether neutral bands pass sound unchanged.
3. Exact block size, overlap and rounding of band edges, and the exact neutral values of an `MbcBand`.
4. What Dolby Atmos does to the effect, and how to detect it and the other conflicts.
5. Whether a `mediaPlayback` foreground service may attach and update effects with the screen off on Android 17, and which service type to declare.
6. Which of the source apps announce their sessions, and whether session 0 processes them over Bluetooth and Android Auto.
7. The visualizer's capture size and rate, and where it taps the sound.
8. What identifies the car in each way of connecting, and how late it appears.

If MBC turns out not to work on the phone, the owner decides between leaving Band Dynamics out there, a workaround, and another architecture.
