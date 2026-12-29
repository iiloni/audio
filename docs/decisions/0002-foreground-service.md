# 0002: The foreground service

- Status: accepted. Not run on a device yet: see [Consequences](#consequences)
- Date: 2026-12-28

## Context

The effects live only as long as Swell's process, so a foreground service has to keep it alive while other apps play. The spec named the type
`mediaPlayback`, which had kept an effect on Spotify's session for ten minutes on the Fold 7. Since then the rules for starting such a service were
compared, for `targetSdk` 37 on Android 14 to 17.

| Rule | `mediaPlayback` | `specialUse` |
| --- | --- | --- |
| What it is for | "Continue audio or video playback from the background" | "Any valid foreground service use cases that aren't covered by the other foreground service types" |
| Start from `BOOT_COMPLETED` (`targetSdk` 35 and up) | Refused, with an exception | Allowed |
| Start from `MY_PACKAGE_REPLACED` | Allowed | Allowed |
| Time limit | None | None |
| Permission at runtime | None | None |
| Google Play | Declared in the console | Declared and reviewed, with the reason in the manifest |

Any type can otherwise be started only while the app is visible, by an action of the user such as a tap on the notification or the tile, or if the user has
turned battery optimization off for the app. **A player that opens a session is no such reason**, though its broadcast reaches the app.

Android 17 also restricts sound from the background: playing, asking for audio focus and changing the volume need a service that was started while the
app was visible or by the user. Swell does none of the three. Effects are not on the documented list, and `Effects.cpp` has no such check.

## Decisions

### `specialUse`

Swell plays nothing itself, so `mediaPlayback` does not describe it, and could not come back after a restart of the device.

### It runs for as long as processing is on

Also while bypassed, and while nothing plays. Stopping it between songs would save a notification, and then depend on starts from the background, which
Android refuses by default.

### Processing is off until the user turns it on

The setting outlives the process and the device's restart. The service stops when it is turned off, and only then.

### When it starts by itself

If the setting is on and the service is not running, each of these tries:

| Moment | Allowed |
| --- | --- |
| The device has started | Yes, for `specialUse` |
| Swell was updated | Yes |
| Swell is opened | Yes |
| Android has ended the process, for memory | By the source: Android creates the service again (`START_STICKY`) and keeps what it had allowed |
| A player opens a session | Only without battery optimization. Matters only if the ones above have failed |

A start that is refused is caught, shown in a notification and on the tile, and made up for when the app is opened or the tile is tapped.

### Players and outputs are followed without a permission

`AudioDeviceCallback` and `AudioPlaybackCallback` say that something has changed, and `getAudioDevicesForAttributes` where media goes. The listener for exactly that is
only for system apps. Nothing says when sound has moved to a new device, so the output is read again after one and three seconds, and the effects are created again once another one has lasted a second. They are also created again for the first few players that start after an effect was created.

## Sources

- Android's documentation: [service types](https://developer.android.com/develop/background-work/services/fgs/service-types),
  [starts from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start),
  [Android 15, `BOOT_COMPLETED`](https://developer.android.com/about/versions/15/behavior-changes-15#fgs-boot-completed) and
  [Android 17, background audio](https://developer.android.com/about/versions/17/changes/bg-audio)
- AOSP (Apache-2.0), `android-17.0.0_r2`: `ActiveServices.java`, `ActivityManagerConstants.java`, `PlaybackActivityMonitor.java`, `AudioPlaybackConfiguration.java`
  and `AudioManager.java` in `frameworks/base`, and `Effects.cpp` in `frameworks/av`

## Consequences

- Whether a `specialUse` service keeps an effect with the screen off is not measured (probe `e` in [hardware-probes.md](../hardware-probes.md)). By the source, the type
  plays no part in it. If it does, changing the type is a line in the manifest, a permission and a constant, and a start after a restart of the device is lost.
- The notification stays for as long as processing is on.
- A maker can be stricter than AOSP. Samsung puts apps to sleep, so the battery setting belongs among the app's banners (spec, 5.4).
