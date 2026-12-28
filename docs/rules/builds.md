---
paths:
  - "**/*.gradle.kts"
  - "gradle/**"
  - "gradle.properties"
  - "app/proguard-rules.pro"
---

# Gradle, versions and packaging

## The host's contract

- `org.gradle.jvmargs`, `kotlin.daemon.jvmargs` and `org.gradle.daemon.idletimeout` in `gradle.properties` are not Audio's alone. The
  host's monitoring recognizes these builds' daemons by exactly `-Xmx3g` and `-Xmx2g`, and `scripts/build-memory.py` counts on what
  builds hold with them. Fetch has the same options and Gradle version, so both apps' builds can share daemons.
- Change them only when the owner has agreed to it for the host, and measure `LIGHT` and `HEAVY` in `build-memory.py` again.

## Versions

- Versions live only in `gradle/libs.versions.toml`. Compose artifacts take theirs from the BOM.
- The minor API level of `compileSdk` (37.2) is a platform package of its own: `sdkmanager "platforms;android-37.2"`. Move `ci.yml` with it.
- `targetSdk` 37 turns on Android 17's rules for background audio, foreground services and large screens. Read its behavior changes
  before raising it further.
- AGP compiles Kotlin by itself. Do not apply the `org.jetbrains.kotlin.android` plugin.
- Room's schemas are exported to `app/schemas` and committed.
- The AutoEq catalog has a database of its own, which is made from its schema and never migrated: a change to either follows
  `tools/autoeq-sync/README.md`.

## Variants

- `dev` and `stable` are the only flavors. `devDebug` is what everyone builds.
- `AUDIO_VERSION_CODE` must be in Audio's reserved range, and defaults to its first. `AUDIO_VERSION_NAME` defaults to `0.1.0`.

## Signing

- `dev` always has the debug key, `devRelease` too, so that `dev.sh android --static` replaces `devDebug` and keeps its data.
- `stableRelease` is signed only when that very variant is requested and `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`,
  `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` are set. It then also needs both `AUDIO_VERSION_*`. Otherwise it is unsigned.
- Never put a signing config on the release build type: it would override the flavors'.
