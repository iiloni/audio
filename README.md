# <img src="branding/swell-brand/stable/swell-icon-stable.svg" alt="" width="40" align="top"> Swell

Swell is an equalizer for Android that changes the sound of other apps, such as your music player. It corrects your headphones, shapes the
sound to your taste, and can switch to other settings when you connect something else. It needs no root and is free and open source.

## Features

**Sound**

- **AutoEq:** corrects your headphones with a curve measured for their model, from a catalog that works offline. You set how strongly it is
  applied, or import a `GraphicEQ:` text file instead.
- **Shared EQ:** 10 bands on top of AutoEq that are the same in all profiles, to take the sound you like to every headphone.
- **Graphic EQ:** 10 bands from 31 Hz to 16 kHz. Start with Flat, Bass boost, Treble boost, Vocal boost or Clear, and keep your own gains as Custom.
  You can also paste band values from elsewhere, and Swell converts them to its 10 bands.
- **Bass Tuner:** raises or lowers the bass below a frequency you choose.
- **Band Dynamics:** turns down only a part of the sound, such as the bass, when it gets too loud.
- **Limiter:** does the same for the whole sound.
- **Headroom and balance:** lowers the level so that boosts don't distort, and turns down the left or right side.
- **Soundstage preview:** a picture that moves with the music and shows what Balance does to it.
- **Live spectrum:** shows the sound behind the curve while you tune. If it runs ahead of what you hear over Bluetooth, you can delay it for
  each output.

**Profiles**

- A profile holds all of these settings. Assign it to Bluetooth devices, wired audio, the speaker or a car with Android Auto, and Swell
  switches to it by itself.
- Save profiles to a file, one at a time or all together with your settings, and import them again.

**Control**

- The power button in the app and the button in the notification switch between your profile and unchanged sound. A quick settings tile turns
  processing on and off.
- Layouts for phones, foldables and tablets, in light or dark, with your wallpaper's colors or Swell's green.

## Installing

Swell needs Android 14 or newer.

1. Download `swell-<version>.apk` from the [latest release](https://github.com/iiloni/swell/releases/latest) and open it. Android may ask you to allow
   installing from your browser or file manager.
2. Open Swell and turn on sound processing. It is off at first.

Later versions come through the app: see [Updates and privacy](#updates-and-privacy). If you prefer
[Obtainium](https://github.com/ImranR98/Obtainium), add `https://github.com/iiloni/swell`. It needs no filter.

## Before you use it

**Use one equalizer at a time.** Turn off Wavelet or similar apps before you turn on Swell: two on the same player can make it suddenly
much louder. While another app controls a player, Swell leaves that player alone and says so. Also check your phone's own effects, such as
Dolby Atmos, as Swell can't tell whether they are on.

**Not every player works right away.** Swell finds players that announce their playback to Android, as Spotify does. For others there are
two options in Settings:

- **Enhanced detection** finds media apps that announce nothing. You set it up once, with [Shizuku](https://shizuku.rikka.app/) or a command from a computer
  (ADB), and allow notification access.
- **Legacy Mode** processes all of the device's sound together. Use it only if enhanced detection doesn't help.

**Permissions** are asked for where they are used, and all are optional:

| Permission | What it is for |
| --- | --- |
| Notifications | The notification with the bypass button. Processing works without it. |
| Microphone | The live spectrum, as Android counts reading the sound that plays as recording. Swell never uses the microphone itself, and reads the sound only while Tune is open. |
| Nearby devices | Telling Bluetooth devices with the same name apart, and recognizing your car |
| Unrestricted battery use | Lets Android start Swell again in the background |
| Installing apps | Installing updates from within Swell |
| Notification access and `DUMP` | Enhanced detection only. Swell uses the access to see which media apps start or stop playing, and turns off every type of notification, so it receives none. |

## Not fully tested yet

The sound processing was measured with a test app over Bluetooth headphones, on a Galaxy Z Fold 7 and a Galaxy Tab S8+. On the tablet the
measured levels were as expected. On the phone the effects work, but their exact levels are not confirmed. The following
has not been fully tested on real devices:

- Cars: Android Auto by cable or wireless adapter, and plain Bluetooth
- Dolby Atmos together with Swell
- Legacy Mode, and enhanced detection through Shizuku or ADB
- What happens during and after a phone call
- Tablets: Swell with a real player, and with the screen off
- The device's own speakers
- Updating from within the app, which needs a second release to try

[docs/hardware-probes.md](docs/hardware-probes.md) has the measurements and what is still open.

## Updates and privacy

Swell needs no account and has no ads or statistics. It uses the internet for one thing: updating itself from this repository's
[releases](https://github.com/iiloni/swell/releases).

- When you open the app, at most once a day, it asks GitHub for the newest version and, if there is one, its release notes. You can turn that
  off in Settings, under Updates.
- It downloads an update only when you tap Update, checks that it is the published file with the same signature, and leaves installing to Android,
  which asks you first.
- It sends nothing about you or your device. Like any website, GitHub sees your IP address.

## Building

Needs JDK 21 and the Android SDK with `platforms;android-37.2`.

```bash
./scripts/dev.sh build                       # the Swell Dev APK
./scripts/dev.sh android                     # install it on your phone and open it
./scripts/dev.sh android --watch             # and again each time you save a file (needs inotify-tools)
./scripts/dev.sh check                       # everything CI checks
```

Swell Dev is the development version. It installs beside Swell and never goes online, so it has no updates. [docs/spec.md](docs/spec.md) says what
Swell does and how, and [AGENTS.md](AGENTS.md) how to work on it.

## License

MIT — see [LICENSE](LICENSE). The bundled headphone curves are from [AutoEq](https://github.com/jaakkopasanen/AutoEq), also MIT: see
[THIRD_PARTY_LICENSES](THIRD_PARTY_LICENSES).
