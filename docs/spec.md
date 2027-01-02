# Swell: product and DSP specification

What Swell is, what v1 contains, and how it processes sound. It is the authority on scope: change it in the same pull request as a decision
that departs from it. Why the foundations are what they are is in [ADR 0001](decisions/0001-architecture.md).

Statements marked **(probe)** are assumptions that have not been tested on the devices yet. The results so far, and what is still open, are in
[hardware-probes.md](hardware-probes.md); what AOSP's source says is in [dsp-reference.md](dsp-reference.md).

## 1. Overview

Swell is a native Android app, without root, that replaces Wavelet for its owner. It matches Wavelet's core modules and adds:

1. Explicit profiles, bound to connections, with a car recognized by its own identity in Android Auto.
2. A real-time spectrum behind the tuning controls.
3. Limiters and compressors for selected frequency ranges.

| Dimension | Decision |
| --- | --- |
| Audience | Personal first, and clean enough for others to build and run. No push for the Play Store. |
| Name | Swell, and Swell Dev for the development version. The brand gives the app this name and its launcher icons, and a green to choose for the interface (5.3). |
| License | MIT, clean-room: no GPL code. AOSP (Apache-2.0) may be read, and AutoEq's data (MIT) is bundled. |
| Android | `minSdk` 34, `targetSdk` 37, `compileSdk` 37.2 |
| Channels | `dev` and `stable`, installable side by side. No preview. |
| Processing | `android.media.audiofx.DynamicsProcessing` and `Visualizer` only. No `MediaProjection`, no native engine, no root. |
| Design | Material 3 Expressive, with the wallpaper's colors by default or Swell's own |

### Target hardware

- **Phone:** Galaxy Z Fold 7, Android 17 (API 37). A narrow cover screen and a large inner one, 600 dp and wider.
- **Tablet:** Galaxy Tab S8+, Android 16 (API 36), its last major version.
- The two have different audio effect HALs: the phone the newer AIDL, the tablet the older HIDL. So everything is tested on both.
- **Headphones:** Sony WF-1000XM4 and Sennheiser Momentum 4 Wireless, with Bluetooth absolute volume on.
- **Volume:** by AOSP's source, an effect on a player's session applies the volume itself, after the limiter. So a threshold means the same at every volume, on any output.
  This does not hold for an effect on session 0, whose sound already has the volume in it.
- **Car:** wired Android Auto mostly, at times a wireless adapter or plain Bluetooth. The car's own equalizer is flat.
- **Sources:** Spotify, YouTube and YouTube Music.
- Samsung's Dolby Atmos may be on. How it interacts is to be probed, and the app points out the conflict.

## 2. Scope

### In v1

| Feature | What it is |
| --- | --- |
| AutoEq | A bundled, searchable offline catalog and the import of Wavelet's `GraphicEQ:` `.txt` files. Curves are never downloaded. The Shared EQ goes with it: 10 bands for all profiles, on top of the curve (3.3). |
| Graphic EQ | 10 bands an octave apart: 31, 62, 125, 250, 500 Hz, 1, 2, 4, 8, 16 kHz. Presets: Flat, Bass boost, Treble boost, Vocal boost, Clear (a strong V: more upper bass and treble, less around 1 kHz). Custom keeps the user's own gains (5.1) |
| Bass Tuner | A static low shelf (`Natural`): cutoff and gain. Transient and sustain are presets of Band Dynamics instead. |
| Band Dynamics | Limiting or compression of chosen frequency ranges. Presets: Hard limiter, Soft limiter, Bass punch / Transient, Bass rumble / Sustain |
| Limiter | Over the full band, last in the chain: attack, release, ratio, threshold, post-gain, and on or off |
| Headroom | Automatic attenuation against clipping, with a safety margin of -1.0 dB by default and a manual override |
| Channel balance | Attenuation only, 0 to -12 dB per channel, stored per profile |
| Profiles and routing | Standalone profiles, bindings to connections, automatic switching, JSON export and import |
| Visualizer | A smooth filled spectrum with peak hold, behind the graphs, and a preview of the soundstage in their place (3.7) |
| Session detection | Works without ADB, and better with Shizuku or ADB |
| Diagnostics | An event log, a debug bundle to copy, and banners for known conflicts |
| Outside the app | A quick settings tile and a minimal notification |
| Updates | Signed releases on GitHub, and an updater in the app (section 8) |

### Not in v1

Parametric EQ, virtualizer, reverb, equal loudness, per-app bypass, a home screen widget, a `CarAppService` screen, and cloud or self-hosted sync.
Do not build these, or prepare for them at a cost.

## 3. Processing

### 3.1 The chain

`DynamicsProcessing` has a fixed order of stages. Each module has one place in it:

| Stage | Module |
| --- | --- |
| 1. Input gain, per channel | Headroom and channel balance |
| 2. Pre-EQ | AutoEq: the curve, which flattens the headphone before any dynamics, and the Shared EQ on top of it |
| 3. MBC | Band Dynamics |
| 4. Post-EQ | The graphic EQ and Bass Tuner, added together |
| 5. Limiter | The full-band limiter |

Bass Tuner belongs in the post-EQ so that it never competes with Band Dynamics for MBC bands.

### 3.2 Headroom

`input gain = -(maxPositiveGain + safetyMargin) + balance`, per channel, where:

- `maxPositiveGain` is the highest point, and at least 0, of AutoEq with the Shared EQ at its strength, graphic EQ and Bass Tuner added together over frequency.
- `safetyMargin` is 1.0 dB by default.
- `balance` is that channel's attenuation, from 0 to -12 dB.

The input gain only reaches frequencies that a pre-EQ band covers, and a disabled pre-EQ band applies it twice. So the pre-EQ's bands are always enabled, at 0 dB
where there is no curve, and the last one ends at half the sample rate, or at 24 kHz if that is lower. While the rate is a guess it ends at 22 kHz: at 48 kHz what is
above passes at full level, but cannot be heard.

MBC and the limiter measure the RMS of a block, not true peaks, so neither can be relied on against clipping. Automatic headroom is on by default,
and the manual override says so when it leaves less than the curves need.

### 3.3 AutoEq curves

- A curve has 127 points, and both target devices process that many pre-EQ bands. AOSP's AIDL effect takes at most 128. A device that takes fewer gets it interpolated at logarithmically spaced
  frequencies, and the app says so with a small badge, such as "32-band mode", in AutoEq and in Diagnostics.
- An imported curve is stored with the points its file has, of any number from two up. One with more than the effect takes is interpolated in the same way.
- **The Shared EQ is the user's own sound on top of every curve.** It is a part of AutoEq, with the bands, limits, presets, Custom and import of the graphic EQ. That stays the profile's own, and the two add up.
  - **Its bands are stored once and are the same in all profiles.** A change is heard at once in the active profile, and in the others when they become active. It starts flat.
  - **It has no switch and no strength of its own:** AutoEq's are for both. It is heard only in a profile that has a curve, so that it changes nothing for a speaker or a car without a correction.
  - It is added to the curve at every FFT bin, and only then are the bins gathered into the pre-EQ's bands. So nothing is lost where one of them has points and the other does not.
- **Each profile has a strength for AutoEq,** from 0 to 100% in steps of 1%. Every gain in dB is multiplied by it, those of the Shared EQ too, so 100%, the default, is both as they are and 0% is flat. There is no more
  than 100%, as that would overdo the correction and take more headroom. `AutoEqSettings.gainAtDb` is the only place that applies it, so the pre-EQ, headroom, the graph and the levels before Band
  Dynamics always agree. The profile keeps its curve unscaled. Another curve keeps the strength, and removing the curve sets it back to 100%.
- The catalog is a snapshot that `tools/autoeq-sync/` makes from a pinned commit of `jaakkopasanen/AutoEq`. It is committed, so no build downloads it. It
  contains **all** measurement rigs and sources. A result names its source, and search puts recommended measurements first, so that many entries for one
  headphone stay readable.
- It ships as a prepopulated Room database with full-text search, together with AutoEq's license and attribution. That database is apart from the user's
  and replaced as a whole when an update of the app brings a new catalog. So a profile keeps a copy of its curve, not the number of a catalog entry.

### 3.4 Band Dynamics

**The user chooses ranges; the app covers the spectrum.** For a range of 60 to 150 Hz the app creates 0–60, 60–150 and 150 Hz up to half the sample
rate, all enabled, and makes the fillers neutral: ratio 1, expander ratio 1, knee 0 dB, pre- and post-gain 0 dB, threshold 0 dB, noise gate at -200 dB.

**A disabled `MbcBand` is not muted and not bypassed.** It passes its range on and still applies its post-gain, and by the source it goes on compressing too. To turn a range off, set
its band to the neutral values; `enabled` does nothing.

- **Number of ranges:** any in the data model. The device's probed maximum of MBC bands, less the fillers needed, is the limit. The screen is designed for one to
  three and scrolls for more.
- **Ranges never overlap,** as the effect gives each frequency to one band only. The controls enforce it: an edge stops at the neighbor, and a whole range goes past it to the other side, if it fits there.
- **Each range can be turned off and have a name.** One that is off keeps its place, name and settings, and its band is neutral. So switching it needs no new effect, and it never warns of clipping. A name has up to 24 characters.
  Each range also has a number that stays with it, wherever it is moved, and that it goes by without a name: "Range 2". A new one gets the lowest number that is free.
- **Edges are FFT bins.** The effect works on discrete bins, 23.4 Hz wide at 48 kHz and 21.5 Hz at 44.1 kHz for a block of 2048 samples. That
  block needs a `preferredFrameDuration` of **40 ms**: Android's default of 10 ms gives 512 samples and bins of about 90 Hz. Every edge snaps to a bin, and a range is at least one bin
  wide: narrower ones would do nothing.
- **Live changes:** cutoffs, thresholds, ratios and gains change on the running effect. Adding or removing a range changes the number of bands, which
  needs the effect released and created again. Moving a range against another or the end of the spectrum does not, although it needs a filler less: another filler is split in two.
- **A new sample rate needs a new effect too.** By the source, a running effect keeps the bins of the rate it was created with, so going from 48 to 44.1 kHz moves every edge down by 8 %
  **(probe)**. On the phone, the speaker runs at 48 kHz and the Momentum 4 at 44.1 kHz. `PROPERTY_OUTPUT_SAMPLE_RATE` does not tell the current output's rate.
  `AudioTrack.getNativeOutputSampleRate` should, by the source **(probe)**. Until a rate is measured it counts as a guess, and edges are placed so that every range works at 44.1 and at 48 kHz.
- **Controls:** low and high frequency, threshold and presets. An Advanced section has ratio, attack, release, knee, pre-gain and post-gain. Pre-gain only
  raises the level that is compared with the threshold and never changes the sound itself, so its label must not promise loudness.
- **MBC works on both target devices.** Where it does not, as reported for some other AIDL devices, the module is unavailable, says why, and Diagnostics shows what was found. It never fails
  silently.

### 3.5 Finding sessions

1. **Without ADB, for everyone:** the broadcasts `ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION` and `ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION`. For apps that send
   none, an optional legacy mode attaches to the global mix (session 0) **(probe)**. It is off by default and replaces the players' own sessions rather
   than joining them, as their sound would otherwise be processed twice.
   - Spotify announces its session on both devices, to a receiver in the manifest too. It can close it and open another while the app runs, so the
     effect has to follow.
   - Any app can send these broadcasts, so the package in them is only a label, session 0 is refused, and at most 16 sessions are kept.
   - Open sessions are saved until the device restarts, because a player announces each only once and the app's process can end while it plays.
2. **Enhanced, with Shizuku or one ADB command:** `android.permission.DUMP` to read the active sessions from `dumpsys media.audio_flinger`, and a
   `NotificationListenerService` to know when to look **(probe)**. It is optional, and the app never asks for it on its own.
   - The permission is granted once, and stays when the device restarts. So Shizuku only runs the command that grants it, which the app also shows for ADB, and need not
     keep running.
   - **Notifications are never received.** The access is only for the media sessions that Android ties to it: which app starts or stops playing. The manifest turns every
     type of notification off, and what plays is not read either.
   - The app looks when a player starts, stops or goes on to something else and when a session is announced or closed, not all the time. If a player says it plays but has no sound yet, it
     looks twice more.
   - Only sessions of installed apps with media playback count: no calls, alarms, notifications or games, and nothing of the system.
   - The parser is a module of its own and returns nothing for what it does not recognize, as the format changes between versions.
   - Found and announced sessions are one list, each session once, and 16 at most. What was found comes first when there are too many.
   - Without the permission or the access, or when either is taken away, the announced sessions remain, and a state says what is missing for Settings and Diagnostics.
     Android tells no app that a permission was granted or revoked over ADB, so that shows at the next look or when a screen asks.

**When another app has an effect on the same player,** such as another equalizer, only one of the two can control it, and that is not ours to win: taking it over would make the player loud
([dsp-reference.md](dsp-reference.md#setting-up-an-engine-that-runs-makes-the-player-loud)). The app stays off that player, Tune says so, and it goes on by itself within about four seconds
of the other app letting go. If the other app takes over an effect of ours that runs, ours is given up at once and the volume restored.

### 3.6 The visualizer

- `Visualizer` needs the microphone permission. Without it the graph has no spectrum and offers, with a small button inside it, to turn it on. The app says why before Android asks.
- **Only in the foreground:** it is created when Tune becomes visible (`ON_RESUME`) and released at once when it does not (`ON_PAUSE`), for the battery and because
  Android shows the microphone indicator meanwhile.
- **The spectrum is our own FFT of `getWaveForm()`, and not `getFft()`.** AOSP's halves its values until they fit 8 bits, so a tone at full scale and one 12 dB below it look the same
  (`docs/dsp-reference.md`). Those are the levels that thresholds are set at.
- It is drawn on a Compose `Canvas` behind the EQ curve, with each active range's threshold as a line across it.
- **The knee is a band around the threshold's line,** from where a range begins to turn sound down to where it does so by its whole ratio. In the bar of the range's level, what is held back gets stronger over the same
  way. With a knee of 0 dB there is only the line.
- A range has its name in the graph where that fits, and its number otherwise. One that is off is only outlined and dashed, without a level, and cannot be dragged.
- The horizontal axis is logarithmic, 20 Hz to 20 kHz, and the vertical one in dBFS, by RMS as the thresholds are. The curve is smoothed over time and interpolated over the coarse
  bins at the low end, and peaks are held and fall slowly.
- **It is captured about 30 times a second and moves at the screen's own rate.** With every picture, the spectrum, its peaks and the ranges' levels go on towards the latest capture: up within
  about 10 ms, down within about 30 ms. That trails the sound less than playing the last two captures back would. What is shown always is between captured levels, so no bar passes a threshold
  that the sound did not. Nothing is drawn once they have arrived, and with Android's setting that removes animations each capture is drawn as it is.
- **It can be held back, for each output, to be in time with the sound.** Android allows for the delay that headphones report, and nothing tells an app the rest (`docs/dsp-reference.md`), so the user sets it by ear: 0 to 500 ms in steps
  of 10, and 0 by default. Each frame is shown that long after its capture, with its peaks and the ranges' levels. The sound does not change.
  - A shorter delay goes on with the latest frame that is due, and a longer one keeps the picture until the next is. What is held is still shown when the music stops, and then nothing runs.
  - It is stored by output, for this device and not in backups, like the graph's width. It never gets into a log or the debug bundle, as an output's key can have a Bluetooth address.
- **Where it taps depends on its session.** On the session of a player it sees the sound before `DynamicsProcessing`, at full scale at every volume. On session 0 it sees
  what is played: after the effect, and lowered by the volume.
- **It shows a player's own session where one has sound, and session 0 otherwise.** Only the first can be compared with the thresholds. As nothing says which session plays, it listens to
  the latest three and to session 0 at once, and shows the first with sound. In Legacy Mode it is session 0, before the effect that is on it.
- What comes before the effect is drawn with the headroom and AutoEq added, as that is what the thresholds are compared with. Each range also has a bar with the level of all
  its sound, pre-gain included. The graph's description for screen readers says which sound it is. The graph itself only says when
  the levels can't be compared with the thresholds: "Spectrum follows the volume" or "Spectrum shows shape only".
- `SCALING_MODE_AS_PLAYED` is the default, as it shows the real level. On session 0 that can be compared with the thresholds only at full volume or with absolute volume, and quiet
  sound is lost in its 8 bits. A setting switches to `SCALING_MODE_NORMALIZED`.

### 3.7 The soundstage

The third view of Tune's graph is a picture of where the sound seems to come from, seen from above with the listener near the bottom. Its look comes from the owner's own MVP.

- **It is a preview and not a measurement,** and says so in its corner. Android gives apps only a mono copy of the sound, so how wide the music itself is cannot be seen. What is drawn is what the settings do to width and
  balance, and the music only brings it to life. A help button beside the note says why.
- **The music moves it in three ranges,** by the level of all sound in each: 20 to 160 Hz a core around the listener (`secondary`), 160 Hz to 2.5 kHz two lobes ahead (`primary`), and 2.5 to 16 kHz a rim around them (`tertiary`).
  They come from the frames that the spectrum has (3.6), with its delay and without a capture of their own, and go by the sound before the equalizers where the spectrum does.
- Each range goes from nothing to all over 32 to 34 dB, with levels of its own, as music has less power the higher it gets. The upper two begin one and a half bins of the capture later, about 70 Hz, or a kick would be seen in the mids too. Sound that is captured as quiet as the volume makes it is raised by up to 24 dB, by the loudest of the
  last moments, so that the picture moves at any volume. More would show the rounding to 8 bits.
- **Balance** turns both the picture and the loudness of its sides: a side that is turned down by 12 dB, the most there is, fades to 18%, and the picture turns to the other by up to 20 degrees, by the difference between the two. With both turned
  down as much, both fade and it stays in the middle.
- **Width** moves the lobes apart, from 16 to 79 degrees on either side, and strengthens the rim. It is 0 as long as no module makes the sound wider.
- It is an AGSL `RuntimeShader` with lines over it, drawn without composing anything. It glides at the screen's own rate like the spectrum, and nothing is drawn once it has arrived or while it is scrolled out of sight.
- **With Android's setting that removes animations, the music does not move it at all,** unlike the spectrum, which then shows each capture as it is: the spectrum is there to be read, and this movement is not. Width and balance follow
  their sliders at once.
- Without the microphone permission or without sound it still shows width and balance, faintly. With `Bypass / Off` it is centered and narrow.

## 4. Profiles and routing

### 4.1 Profiles

A profile is a complete snapshot of every module: AutoEq reference, curve and strength, graphic EQ, Bass Tuner, Band Dynamics, limiter, headroom and balance. Nothing is
inherited from another profile. The Shared EQ (3.3) is the one thing that profiles have in common, and none of them stores anything of it.

- **Bypass / Off** is built in and cannot be deleted. It turns processing off and leaves the service running. It is the only bypass there is: the notification's selects it too. A
  profile that cannot be read acts like it.
- **Default** is whichever profile the user chooses for connections the app does not know. It can be Bypass.
- **A new installation** has one profile, "My profile", which is flat, active and the default, so that the first thing the user tunes is heard.
- **Names are unique.** A new profile or a copy whose name is taken gets a number, as in "Car (2)".
- **Deleting a profile** makes its connections unknown again. If it was the default, Bypass takes its place, and never another profile, which would be made for something else. If it was
  active, the default does.

### 4.2 Connections

Profiles and connections are separate, and many connections can be bound to one profile: one car profile can have wired Android Auto, the wireless adapter
and the car's plain Bluetooth.

**The sound gets the profile of what it plays on:**

1. **Android Auto wins over everything,** as `CarConnection` reports `CONNECTION_TYPE_PROJECTION`, also over a connected headset.
2. **Otherwise it is the output that Android plays media on.** With headphones on the cable and over Bluetooth, that is the pair last connected or picked in the system's output switcher.
3. **If Android names several outputs or none,** the highest of what is connected wins: wired audio (USB-C or 3.5 mm), Bluetooth (by address, and by name if there is none), the speaker.

Other outputs, such as a cast device or HDMI, can't be bound and get the Default profile.

**Which car it is:** `CarConnection` says only that something projects, and USB gives generic metadata without a further permission. So when projection starts, the app looks at the
devices connected for `HEADSET` (HFP) and `A2DP`, which needs `BLUETOOTH_CONNECT`. The head unit's Bluetooth address identifies the car, and is the same in plain Bluetooth. HFP can
come one to three seconds after projection **(probe)**, so the app looks for five seconds before it settles on "Android Auto — Unknown Car". A device that is bound as a car is taken
after the first second. A headset that is connected in the car is not taken for it. Every assumption about cars is in `CarRecognition.kt`, and the event log has what each decision was
based on, so that one drive is enough to correct them.

**No flapping.** While the app waits, the profile stays as it was:

| Change | Counts after |
| --- | --- |
| To another output | 1 s, the time after which the effects are created again |
| To the speaker or another output that can't be bound, as when headphones drop out | 3 s |
| Android Auto starts | 1 s, and then the search for the car |
| Android Auto ends | 5 s |

The app follows connections while processing is on or its screen is open, through callbacks and broadcasts, and never polls.

A binding is to Android Auto in one car, a Bluetooth device, wired audio of either kind, or the speaker. One connection has one profile at most, and it can be Bypass.

**An unknown connection** gets the Default profile, and the profile button's window offers to bind it to a profile or to create one for it. A car that was not recognized can't be bound.

**Choosing a profile by hand** holds until the next change of connection, and a pick in the system's output switcher is one. A restart of the app with the same output is none. A switch
turns automatic switching off altogether, and turning it on applies the output's profile at once.

**Without `BLUETOOTH_CONNECT`** everything but the car still works: Bluetooth audio is told apart by what Android gives without it, and Android Auto is an unknown car. The profile button's window
says so and asks for the permission where it helps, in a car or with headphones that are not bound.

### 4.3 Backup

Profiles, bindings and settings are exported to JSON through Android's file picker, all together or one profile to share. The root has an integer
`schemaVersion`. Bindings come along on import, and one whose device is not paired there gets a warning that blocks nothing. Android's own backup is off, as
bindings contain Bluetooth addresses.

- **All or nothing:** every value is checked against the limits in `dsp`, and one that is missing, unknown or out of range refuses the whole file. So does a `schemaVersion` that is newer
  than the app. Older ones are upgraded.
- **Nothing of the user's is replaced unless they choose it,** separately for profiles, bindings, and the app's settings with the default profile. Without that, a profile whose name is taken by
  one with other settings is added with a number, and a connection that is bound already stays as it is. Importing the same file twice adds nothing.
- **The Shared EQ** is in the file once, also while it is flat. An import takes it over where that replaces nothing: the user has set none, and no profile has a curve that it would be heard with. Otherwise it is a choice of its
  own, as it changes how the user's profiles sound. A file from before the Shared EQ leaves the user's as it is.
- **A profile shared alone** has no bindings, as the names of the user's devices are personal like their addresses. If it has a curve it brings the Shared EQ along, without which it would sound different.

## 5. The app

### 5.1 Layout

Three destinations: **Tune**, **Profiles** and **Settings**.

| Width | Navigation | Tune | Profiles |
| --- | --- | --- | --- |
| Compact | Floating toolbar | One column | List, then detail |
| 600 dp and wider | Rail | Graph with spectrum on the left, module cards on the right; or the graph at full width, cards below it | List on the left; connections and actions on the right |

- **Height goes to the content.** The three destinations have no title: the navigation shows which one it is, and screen readers hear its name. Pages inside one have a title bar with a back arrow.
  Content scrolls under the status bar, which stays readable, and behind the toolbar, and every list ends clear of it.
- **The toolbar floats and stays,** as it is small and the only way to the other destinations. Only an open card in Tune sends it away, below. Its labels are there at 360 dp and the usual text size. With large text it has icons only.
  The selected destination's background covers its icon and label, also in the rail, and its corners follow its place in the toolbar.
- **The rail has the destinations in the middle of its height,** and the two buttons at its foot.
- **The profile button is beside the toolbar,** in reach of the thumb, or at the foot of the rail. It shows the kind of output, with a dot if that has no profile. It opens a small floating window that
  names the active profile and the output, and is there to switch profiles, turn automatic switching on or off, and bind an unknown connection. The window stays by the button when the phone is
  folded or rotated.
- **The power button switches between Bypass and the last profile,** as the notification does (5.2). It is at the end of the toolbar, or above the profile button at the foot of the rail, and
  beside it in a low window. It is a circle, filled while the sound is processed and only outlined while it is not. Screen readers hear a switch that is on, off or bypassed.
  - It shows a tap at once, and after quick taps the last one counts.
  - While processing is off or has failed, it shows off. A tap then turns processing on, asks for the permission for notifications if that is missing, and leaves Bypass if there is a
    profile to resume.
  - With nothing to resume, a tap opens the profile window.
- **Tune's graph changes one thing at a time:** `Equalizer` or `Dynamics`. `Soundstage`, the third choice, puts a picture in its place that only shows (3.7). Everything in the graph can also be set in the cards, with a slider or as a number. On a compact window that is
  high enough it takes about a third of the height, up to 280 dp, and stays while the cards scroll or one of them is open. Nothing is written below the switch: a module that is off is turned on in its card.
- **The cards are a list of single lines, and one at a time opens over the whole settings area.** A line has the module's name, what it is set to, its switch and any warning. None is open at first.
  - A tapped card grows from its line until it fills the area, and the others fade. The graph stays where it is, live, and its points can be dragged. The arrow in the card's heading, the back gesture and
    Escape bring the card back to its line, with the list scrolled as it was. A back gesture moves the card with the finger. With Android's setting that removes animations it switches at once.
  - The heading stays at the top. The controls have the rest, and scroll only if they do not fit.
  - The toolbar slides away meanwhile, for its height, and the card has the power button in its heading. A rail takes no height, so it stays, and the card needs no such button.
  - The controls are in as few columns as fit without scrolling, up to three, so that sliders are as long as possible. Ranges of Band Dynamics are beside each other where the width allows.
  - The graphic EQ has its ten bands in rows, each with its slider and its buttons in one line. All ten are in view on a phone of 411 x 960 dp and on an unfolded one. With large text a slider has a line of its own.
  - In a window that is too low for the graph to stay, an open card has it at its side, whatever was chosen for the list. In one that is also narrow, such as half of a phone's screen, a lower graph is above it,
    without the `Equalizer` / `Dynamics` row.
  - `Bypass / Off` from the open card's power button leaves the card open for comparing, with its controls off and the graph flat. Once it is closed, Tune is as below for `Bypass / Off`.
  - The card stays open when the phone is folded or rotated, the layout, the profile or the output changes, and the process is ended. No announcement of an update comes up over it.
  - A screen reader's or keyboard's focus goes to the heading of the open card, and stays on it on the way back. What is hidden cannot be reached.
- **The three names of that switch always have the same size,** from 14 down to 11 sp. Where they don't fit beside the buttons at the end of their row, those get a row of their own below. Where they don't fit there either, as with
  large text, the switch has icons, and screen readers hear the names.
- **The spectrum's delay is set in a small window,** which a button at the end of the `Equalizer` / `Dynamics` row opens while there is a spectrum. It names the output and lies over the cards, so that the graph stays in sight. With `Bypass / Off`
  a compact window has no such row, and none is added for it.
- **The scale for gains only changes when the user changes it,** and never with the curve, so that changes, presets and profiles can be compared by eye. A tap on its numbers, at the right of the graph, goes from
  ±18 dB, the default, to ±24 and ±12. About nine in ten of the catalog's curves fit into ±18, and the graphic EQ and Bass Tuner together into ±24. A curve that goes further runs along the edge. The choice is for
  the device, like the graph's width, and not in profiles or backups.
- **The curve glides when a tap changes it,** in about a quarter of a second: a module's switch, a preset, a typed value, another AutoEq curve or another profile. It never overshoots. While a
  finger drags a point or a slider, the curve stays with the finger. With Android's setting that removes animations it changes at once.
- **Every value has a minus and a plus button,** on either side of its number. A tap is one step. Holding repeats and speeds up, and counts as one change, as a drag does. The number can be tapped to type one.
  - A step is 0.5 dB, 1% of AutoEq's strength, 6 to 8 percent of a time or ratio, and less than a semitone of a frequency: 1 Hz up to 50 Hz, 2 up to 100, 5 up to 200, 10 up to 500, 20 up to 1 kHz and so on. A step back leads to where the last
    one began. Arrow keys and screen readers have the same steps.
  - The number is as wide for every value, so that no button moves away under a finger.
  - Screen readers have one element for each value, its slider, which also opens the field for typing.
- **From 600 dp, a toggle below the graph, at the end of the `Equalizer` / `Dynamics` row, gives it the full width,** with the cards under it. Side by side is the default.
  - The cards have as many columns as fit, up to three: two on an unfolded phone and an upright tablet, three on a tablet on its side. They are read one column after the
    other, in their usual order, and each always is in the same column.
  - The graph takes about two fifths of the height, from 200 to 440 dp, and stays while the cards scroll. In a window that is too low for that, as on a phone on its side
    or with very large text, it scrolls with them.
  - The choice is remembered for the device and not in backups, as it is about its screen. Compact windows ignore it.
  - Switching, folding or rotating interrupts nothing: a drag, the open card, the graph's mode, the card in view and the spectrum stay.
- **Custom is a preset of the graphic EQ that holds the user's own ten gains,** one for each profile. Choosing another preset keeps it, and choosing Custom brings it back.
  - While Custom is chosen, every edit changes it. All ways to edit count: a slider, a typed value and a point in the graph. A drag that ends where it began is no edit.
  - Editing a preset is heard at once and creates Custom if there is none. One that exists is never touched: a button, `Replace Custom`, saves the edited gains there. It is only there while there is
    something to replace. It asks nothing first, and becomes `Undo` until something else in the graphic EQ is changed or Tune is left.
  - Edited gains stay with the profile, and the preset they came from stays selected with a pencil and as "Bass boost, edited". Choosing any preset, the same one too, drops them.
  - Without a Custom, choosing it saves what is heard now.
  - What is selected is stored, and not found by comparing gains. So a Custom may equal a preset, and a preset that gets other values in a later version changes no profile: one that has the old values keeps
    them, shown as edited.
- **Band values can be imported into the graphic EQ from a pasted or typed list.** `Import values` is at the end of the line of presets, where `Replace Custom` and `Undo` are too. That line scrolls and has an icon for the import, unless the card is wide enough for all of it. It opens a sheet that shows the ten gains
  that result. Its button saves them as Custom and selects it, and says `Replace Custom` where there is one. Nothing changes before that, and `Undo` takes it back, as above.
  - The list has gains in dB from the lowest band to the highest, or pairs of a frequency and a gain, such as a `GraphicEQ:` line. A comma that can be a decimal one or a separator is read as a decimal one, and the
    sheet says so and offers the other reading.
  - Ten gains are the ten bands as they are. Any other number has no frequencies, so they are assumed: 5 bands from 63 Hz to 16 kHz, 9 from 63 Hz to 16 kHz, 15 from 25 Hz to 16 kHz, 30 from 25 Hz to 20 kHz and 31 from 20 Hz
    to 20 kHz, after ISO 266's preferred frequencies. Of any other number, each has an equal share of 20 Hz to 20 kHz. The sheet shows the range, and the user can correct it.
  - The conversion is the least-squares fit of our curve to the list's from 20 Hz to 20 kHz, every octave counting the same. A smooth curve is met within about 0.7 dB. Ten bands cannot follow a peak a third of
    an octave wide: it becomes lower and wider.
  - Gains beyond ±12 dB are set to that limit, and the sheet names the bands.
  - An error names the value and leaves the text as it is. The clipboard is only read when the user pastes, and nothing leaves the device.
- **The Shared EQ is in the card of AutoEq,** below the strength, with the controls of the graphic EQ. A line under its name says in how many profiles a change is heard. Without a curve that line says to choose
  headphones first, and the bands are off.
  - It is in the graph's curve like all equalizers. The points in the graph always are the graphic EQ's, so that no drag there changes another profile by accident.
  - `Undo` takes back an import or `Replace Custom` for all profiles, as those were for all.
  - AutoEq's line in the list and in a profile's summary ends in "with Shared EQ", unless that is flat.
- **Each range of Band Dynamics folds to one line** with its name, its frequencies, its switch and any warning. A new range is open, and so is one that is alone. What is open stays with its range when that moves.
  - In the graph a whole range can be dragged past another. It stops at the neighbor, and goes to the other side when that is less than half as far from the finger's place, so about two thirds of the way. The same
    holds on the way back, so it does not jump to and fro at the border. Where it does not fit, it stays, or goes on to the next gap where it does.
  - `Move lower` and `Move higher` do the same without a drag, and are off where there is no room.
  - It keeps its name, settings and number, and the drag goes on with it.
- **The cards have no help text,** as it would take the height that the controls need. The line below a card's title says what the module is set to, in the list and open: "Off", "Flat", "Above -6 dB". On an open card
  a help button beside the title opens a dialog that says what the module does and then what each control does. Band Dynamics has one for all its ranges. Only warnings, errors and current values are on the card itself.
- With `Bypass / Off` Tune shows the graph without anything to drag, and leads to the profiles.
- Orientation and aspect ratio are never locked, as Android 17 ignores that on large screens.

### 5.2 Outside the app

- **Quick settings tile:** turns processing on and off. A long press opens the app. On and off never changes the active profile, so Bypass stays selected.
- **Notification** of the foreground service: active profile, detected output, and one action, Bypass or Resume. Bypass selects the built-in profile, wherever the active one came
  from. Resume selects the last active profile that was not Bypass, or the default if that is gone. If both are gone or the default is Bypass, there is no Resume. The power button in the app does the same.
- **The service** has the type `specialUse` and runs for as long as processing is on, also while bypassed or while nothing plays. It starts again after a restart of the device and an update.
  Where Android refuses a start, a notification and the tile say so, and opening the app makes up for it. It works without the permission for notifications. Why is in
  [ADR 0002](decisions/0002-foreground-service.md).

### 5.3 Look

The user chooses light, dark or system, and where the colors come from: **Material You**, from the wallpaper, which is the default, or **Swell**, a Material scheme
computed from the emerald of the icon. Backups have that as `dynamicColor`, true for Material You. Swell Dev has the same emerald.

The launcher icon has the brand's emerald in Swell and the owner's shared light blue in Swell Dev, and a layer for themed icons.
Swell Dev otherwise looks the same.

### 5.4 Diagnostics

Under Settings:

- The last 50 or so routing and session events, with times
- Active Bluetooth and Android Auto identifiers and audio session IDs
- The HAL, as far as it can be told, and the probed limits of EQ and MBC bands
- The state of Shizuku and ADB
- The visualizer's capture size, and whether it taps before or after the effects
- **Copy debug bundle,** as text. Apps, devices, addresses and profiles have only a number in it, the same one throughout. The screen itself shows the real names

**Banners** can each be dismissed for good. Settings shows all that apply. Tune shows one thing at a time: that the processing is off or failed, then that another app controls a player's
sound, and otherwise the most important banner. The second cannot be dismissed, and is there only while something plays. It names the player if Android tells its name, and never the other
app, which Android does not tell.

- **Battery use** other than Unrestricted, first of all, as Android then may not let the service start from the background. A row in Settings stays after the banner is gone.
- **Sound Assistant** is installed. Whether one of its effects is on cannot be read.
- **Dolby Atmos and the UHQ upscaler** have no documented way to be read. The app never claims that they are on: every Samsung device gets one hint to check them. The debug bundle has the values of
  Samsung's undocumented settings for them, marked as not confirmed.

**The main switch** is the first thing in Settings, and in a new installation Tune offers it too. Turning it on asks for the permission for notifications, and goes ahead whatever the answer.

### 5.5 Updates

Swell updates itself from its [GitHub Releases](https://github.com/iiloni/swell/releases). Why it works as it does is in [ADR 0004](decisions/0004-self-updater.md).

- **This is all that Swell uses the internet for.** When the app is opened, at most once a day, it asks GitHub for the newest version, and for its release notes if that is newer. It downloads the
  update only when the user taps Update. Nothing in a request is about the user or the device, but GitHub sees the IP address, as any website does.
- **The daily check can be turned off.** The app then goes online only when the user asks.
- **The Updates page in Settings** shows how far an update has got, its release notes, the installed version and the one next step, beside what it is about: check, update, cancel, allow installing, install.
- **Nothing is installed unchecked.** The file has to be the published one, for this app, newer, and signed with the same key. Otherwise it is deleted. Then Android's installer asks the user.
- **Each new version is announced once,** by a dialog that waits until the user is not in the middle of something.
- **Sound processing stays on.** An update ends the app, and the service starts again by itself.
- **Swell Dev has no updates,** and no permission to go online.

## 6. Technology

Versions are in `gradle/libs.versions.toml`.

- **UI:** Kotlin, Jetpack Compose, Material 3 Expressive. The floating toolbar, the rail and two panes are laid out by window width, without the adaptive pane scaffolds
- **Dependencies:** wired by hand in `AppContainer`, with constructor injection (ADR 0001)
- **Storage:** Room for profiles, bindings and the Shared EQ, and in a database of its own for the AutoEq catalog; Preferences DataStore for settings, and in files of their own the open sessions, the dismissed banners and the width of Tune's graph, which no backup has
- **JSON:** `kotlinx.serialization`
- **State:** coroutines, `StateFlow` and `SharedFlow`
- **Car:** `androidx.car.app.connection`
- **Privileged access:** Shizuku's official `api` and `provider`
- **Structure:** one `:app` module, with the packages in [rules/app.md](rules/app.md)

## 7. Milestones

0. **Foundations and probes.** The project itself, then a small probe app and an audit of AOSP's `DPFrequency.cpp`, run on both devices over speaker, headphones and Android Auto. Findings go in
   `docs/hardware-probes.md`. The owner let the rest go ahead on 2026-12-28 with some probes still open.
1. **Service and sessions.** Foreground service, notification, tile, and both ways of finding sessions.
2. **DSP core and AutoEq.** The immutable model, its math and controller with unit tests, `tools/autoeq-sync/`, search and import.
3. **Profiles and routing.** Storage, bindings, car recognition, automatic switching, backup.
4. **Interface.** The adaptive screens, the visualizer, Diagnostics and banners.

Milestone 0 has to answer the following. `docs/hardware-probes.md` has the answers so far; 4 and 8 and parts of 2, 5, 6 and 7 are open.

1. How many pre-EQ and MBC bands each device really processes, tested by ear: a HAL can accept more than it applies.
2. Whether MBC compresses at all on the phone, and whether neutral bands pass sound unchanged.
3. Exact block size, overlap and rounding of band edges, and the exact neutral values of an `MbcBand`.
4. What Dolby Atmos does to the effect, and how to detect it and the other conflicts.
5. Whether a foreground service may attach and update effects with the screen off on Android 17. A `mediaPlayback` one may; the type to declare is `specialUse` (ADR 0002), which is still to be tested.
6. Which of the source apps announce their sessions, and whether session 0 processes them over Bluetooth and Android Auto.
7. The visualizer's capture size and rate, and where it taps the sound.
8. What identifies the car in each way of connecting, and how late it appears.

MBC does work on the phone, so Band Dynamics needs no workaround there. Its exact levels are still to be confirmed with Dolby Atmos off.

## 8. Releases and updates

- **Releases:** signed APKs on GitHub Releases, one for all processor types, in one channel. [releases.md](releases.md) has the details, and
  [ADR 0003](decisions/0003-releases.md) the reasons.
- **The updater:** Swell checks there for a newer release, downloads its APK, verifies it against the release's description and against the installed app's signature, and hands it to
  Android's installer. The user confirms every update. This is the only thing Swell uses the network for, and it sends nothing about the user or the device.
- Swell Dev has no updates.
