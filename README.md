# audio

> Working alias — final name and branding are deferred.

Native Android, non-root audio DSP app built on Android's `DynamicsProcessing` and `Visualizer` APIs (Kotlin, Jetpack Compose, Material 3 Expressive).

## Highlights (v1)

- **AutoEq** offline database + Wavelet `GraphicEQ:` `.txt` import
- **10-band Graphic EQ** + Bass Tuner (`Natural`)
- **Band Dynamics** (selective-range limiters/compressors via `DynamicsProcessing.Mbc`) + full-band post-limiter
- **Headroom** auto-attenuation (`-1.0 dB` default safety margin) + per-profile channel balance
- **Explicit Profiles & Routing** with many-to-one connection bindings and per-vehicle Android Auto fingerprinting
- **Real-Time FFT Visualizer** (foreground-only, smooth filled curve + peak-hold, layered behind tuning graphs)
- **Tiered Session Detection** (zero-ADB baseline + optional Shizuku / ADB `DUMP` enhanced mode)

## License

MIT — see [LICENSE](LICENSE).
