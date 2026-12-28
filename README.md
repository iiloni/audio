# audio

> Working alias — final name and branding are deferred.

Native Android, non-root audio DSP app built on Android's `DynamicsProcessing` and `Visualizer` APIs (Kotlin, Jetpack Compose, Material 3 Expressive).

## Planned for v1

- **AutoEq** offline database + Wavelet `GraphicEQ:` `.txt` import
- **10-band Graphic EQ** + Bass Tuner (`Natural`)
- **Band Dynamics** (selective-range limiters/compressors via `DynamicsProcessing.Mbc`) + full-band post-limiter
- **Headroom** auto-attenuation (`-1.0 dB` default safety margin) + per-profile channel balance
- **Explicit Profiles & Routing** with many-to-one connection bindings and per-vehicle Android Auto fingerprinting
- **Real-Time FFT Visualizer** (foreground-only, smooth filled curve + peak-hold, layered behind tuning graphs)
- **Tiered Session Detection** (zero-ADB baseline + optional Shizuku / ADB `DUMP` enhanced mode)

## Building

Needs JDK 21 and the Android SDK with `platforms;android-37.2`.

```bash
./scripts/dev.sh build                       # the Audio Dev APK
./scripts/dev.sh android                     # install it on your phone and open it
./scripts/dev.sh check                       # everything CI checks
```

Nothing can be tuned yet: the app is a skeleton. [docs/spec.md](docs/spec.md) says what it will be, and [AGENTS.md](AGENTS.md) how to work on it.

## License

MIT — see [LICENSE](LICENSE). The bundled headphone curves are from [AutoEq](https://github.com/jaakkopasanen/AutoEq), also MIT: see
[THIRD_PARTY_LICENSES](THIRD_PARTY_LICENSES).
