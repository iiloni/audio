# <img src="branding/swell-brand/stable/swell-icon-stable.svg" alt="" width="40" align="top"> Swell

Native Android, non-root audio DSP app built on Android's `DynamicsProcessing` and `Visualizer` APIs (Kotlin, Jetpack Compose, Material 3 Expressive).

## Planned for v1

- **AutoEq** offline database + Wavelet `GraphicEQ:` `.txt` import
- **10-band Graphic EQ** + Bass Tuner (`Natural`)
- **Band Dynamics** (selective-range limiters/compressors via `DynamicsProcessing.Mbc`) + full-band post-limiter
- **Headroom** auto-attenuation (`-1.0 dB` default safety margin) + per-profile channel balance
- **Explicit Profiles & Routing** with many-to-one connection bindings and per-vehicle Android Auto fingerprinting
- **Real-Time FFT Visualizer** (foreground-only, smooth filled curve + peak-hold, layered behind tuning graphs)
- **Tiered Session Detection** (zero-ADB baseline + optional Shizuku / ADB `DUMP` enhanced mode)

## Updates and privacy

Swell needs no account and has no ads or statistics. It uses the internet for one thing: updating itself from this repository's
[releases](https://github.com/iiloni/swell/releases).

- When you open the app, at most once a day, it asks GitHub for the newest version. You can turn that off in Settings, under Updates.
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

Nothing can be tuned yet: the app is a skeleton. [docs/spec.md](docs/spec.md) says what it will be, and [AGENTS.md](AGENTS.md) how to work on it.

## License

MIT — see [LICENSE](LICENSE). The bundled headphone curves are from [AutoEq](https://github.com/jaakkopasanen/AutoEq), also MIT: see
[THIRD_PARTY_LICENSES](THIRD_PARTY_LICENSES).
