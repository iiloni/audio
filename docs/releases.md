# Releases

Audio is published as a signed APK on [GitHub Releases](https://github.com/iiloni/audio/releases), with its checksum and a small description that the
app's own updater reads. Why it works this way is in [ADR 0003](decisions/0003-releases.md).

**Publishing is off** until the owner has done the [one-time setup](#one-time-setup) and the repository variable `RELEASES_ENABLED` is `true`. Until then both workflows fail at
their first step. Once it is on, every run of Tag release and every pushed `v*` tag publishes to all who have Audio installed, so each needs the owner's specific approval.

## Versions

- There is one channel, `stable` (`org.iloni.audio`). Audio Dev is never published.
- A release is a tag such as `v0.1.0` on a commit of `main`: plain SemVer, without suffixes. **A tag is never moved or used again.** If something is wrong with a release, the
  next version puts it right.
- The version name is the tag without its `v`.
- The version code is **1,300,000,000 plus the run number of the Release workflow**, so from 1,300,000,001 to 1,399,999,999, the range reserved for Audio.
  `scripts/release.py` and `app/build.gradle.kts` both check it. Running a run again keeps its number.
- **Never rename or replace `release.yml`:** the count would begin again at 1, and Android refuses an update with a lower code.

## What a release has

Exactly these three files. The names and fields are a contract with the updater in every installed app, and with Obtainium.

| File | What it is |
| --- | --- |
| `audio-<version>.apk` | The app, for all processor types |
| `audio-<version>.apk.sha256` | Its checksum as `sha256sum` writes it: 64 lowercase hex digits, two spaces, the APK's name, a line break |
| `audio-release.json` | The description below |

```json
{
  "schemaVersion": 1,
  "tag": "v0.1.0",
  "version": "0.1.0",
  "channel": "stable",
  "applicationId": "org.iloni.audio",
  "versionCode": 1300000001,
  "commit": "<the source commit, 40 hex digits>",
  "signingCertSha256": "<the certificate's digest, 64 hex digits>",
  "apks": [
    { "abi": "universal", "name": "audio-0.1.0.apk", "sha256": "<64 hex digits>", "size": 4981629 }
  ]
}
```

- `schemaVersion` changes only when an updater that knows the old one could no longer read the file. Such a change locks out every installed app that has not
  been updated before.
- The description of the latest release is always at `https://github.com/iiloni/audio/releases/latest/download/audio-release.json`.
- **Obtainium:** add `https://github.com/iiloni/audio`. No filter is needed, as there is one APK.

## One-time setup

These steps are the owner's. An agent does none of them without specific approval, and never asks for a password in a chat.

1. **Create the signing key,** outside every checkout, with JDK 21. Choose a password when asked:

   ```bash
   umask 077
   mkdir -p ~/.local/share/audio-signing
   keytool -genkeypair -storetype PKCS12 \
     -keystore ~/.local/share/audio-signing/release.keystore \
     -alias audio-signing -dname 'CN=Audio' \
     -keyalg RSA -keysize 3072 -validity 10000
   ```

   The name in `-dname` is public in every APK. The key is Audio's alone, not one of another app.
2. **Back up the file and its password** in two places, such as a password manager and an offline copy. Android takes updates only from the same key: if it is lost, everyone
   has to uninstall Audio, with their profiles, to get a newer version.
3. **Set four repository secrets.** The last three commands ask for the value without showing it:

   ```bash
   base64 -w 0 ~/.local/share/audio-signing/release.keystore | gh secret set ANDROID_KEYSTORE_BASE64 -R iiloni/audio
   gh secret set ANDROID_KEYSTORE_PASSWORD -R iiloni/audio
   gh secret set ANDROID_KEY_ALIAS -R iiloni/audio
   gh secret set ANDROID_KEY_PASSWORD -R iiloni/audio
   ```

   | Secret | Value |
   | --- | --- |
   | `ANDROID_KEYSTORE_BASE64` | The keystore file, as Base64 |
   | `ANDROID_KEYSTORE_PASSWORD` | The password |
   | `ANDROID_KEY_ALIAS` | `audio-signing` |
   | `ANDROID_KEY_PASSWORD` | The same password again: a PKCS12 file has only one |

4. **Protect the tags:** *Settings › Rules › Rulesets › New tag ruleset*, active, for the pattern `v*`, with *Restrict updates* and *Restrict deletions*. Leave
   *Restrict creations* off, or the workflow cannot tag. The ruleset that protects `main` does not cover tags.
5. **Turn publishing on:** `gh variable set RELEASES_ENABLED -R iiloni/audio --body true`. Any other value, `TRUE` included, turns it off again.

The repository has to stay public, as the updater and Obtainium download without an account. No access token is needed: the workflows use the one that GitHub gives each run.

## Publish a version

After the owner's approval:

```bash
python3 -I scripts/release.py changelog            # what would be in it; fetch the tags first
gh workflow run tag-release.yml -R iiloni/audio --ref main -f version_type=minor
```

`version_type` is `patch`, `minor` or `major`, counted from the highest version so far. The first release takes `minor`, which gives `v0.1.0`.

### What happens

1. **Tag release** takes the commit that `main` is on. It waits until CI's `check` and `validation` have passed for it there, and works out the next version. A separate job, which can
   write but runs no code of the repository, creates the tag and starts Release.
2. **Release** requires a release tag on a commit of `main`, a version and a version code above all published ones, and the same pass of CI, as a tag
   can also be pushed by hand.
3. It builds `stableRelease`. The key is in a temporary file only for the steps that need it, and is removed even if they fail.
4. It checks the APK before anything is published:

   | Check | How |
   | --- | --- |
   | It is `org.iloni.audio`, with the tag's version and the run's version code | `aapt2` and Gradle's own description of the build |
   | It is signed once, with the release key and scheme v2 or newer, and not with a debug key | `apksigner`, compared with the certificate in the keystore |
   | It is neither debuggable nor for tests only | `aapt2` |
   | It is the optimized `stableRelease`, as one APK | Gradle's description, and the marker that R8 leaves in the code |

5. It uploads the three files to a draft with the release notes, and publishes that if the tag still names the commit that was built. The notes list the Conventional Commits since the
   last version. The release is then GitHub's latest.

### If it stops

| Where | What to do |
| --- | --- |
| Tag release, at CI | Nothing was tagged. Run CI again until it passes, or merge a fix, then start Tag release again. |
| Release did not start | `gh workflow run release.yml -R iiloni/audio --ref v0.1.0`, with the tag that Tag release has created |
| Release, at a build or a download | Run the failed jobs of the same run again: `gh run rerun <run> --failed`. The version code stays the same. |
| Release, at a check of the APK | Merge a fix and release the next version. The tag stays without a release. |
| Release, while publishing | Run the failed jobs again, and it goes on with its draft. After a week the built APK is gone: then run all jobs, without `--failed`. |
| Release, as its version code is too low | Another version was published in between. Start Release anew on the tag, as if it had not started. |
| Release, as a higher version is published | Release the next version from `main`. |
| After it was published | It is never changed. Release a new version. |

Tag release refuses a commit that has a release tag already, and one that is older than the last release.

## Build one here

`./scripts/dev.sh build stable release` makes an unsigned APK. It is signed only with the variables in [rules/builds.md](rules/builds.md), "Signing". To try that, use a
throwaway key, and add `--no-configuration-cache`, as that cache would store the passwords. Never install the result over the published app.
