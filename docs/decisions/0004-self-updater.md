# 0004: The app updates itself

- Status: accepted. Not run against a real release yet, as there is none: see [Consequences](#consequences)
- Date: 2026-12-28

## Context

Audio is published on GitHub Releases and in no store, so without help nobody learns of a new version. The owner's other apps update themselves, and Audio should too. What a
release has is in [releases.md](../releases.md). The updater is adapted from Fetch's, which is the owner's own code under MIT.

It is the first thing in Audio that uses the network. It also installs software, so whoever could feed it a file would own the app.

## Decisions

### What goes online

Only requests to GitHub, over HTTPS, without an account or cookies. The `User-Agent` is `Audio-Updater`, in place of Android's own, which names the device's model. GitHub still sees the IP address.

| Request | When |
| --- | --- |
| The description of the latest release | When the app is opened and the last answer is a day old, and when the user asks |
| The release notes, from GitHub's API | Only if that release is newer |
| The checksum file and the APK | Only when the user taps Update |

The description has a fixed address that is not limited like the API, which takes 60 requests an hour from one address. So the limit can only cost the release notes.

### The daily check can be turned off

Fetch has no switch for it. Audio promised until now that it needs no network, so whoever wants that back can have it. It is on by default: an update that nobody hears of helps nobody. The switch
is part of the updater's own file and not of a backup, as it is about one device.

### A day is counted by the clock, not by the process

The service keeps the process alive for weeks, so "once for each start of the process", as in Fetch, would mean almost never. The app checks whenever it comes to the screen, if a day has passed since
GitHub last answered. Without a connection it tries again after an hour. The service itself never goes online.

What was found is stored with the time, so that a new process still has it, and its announcement, without asking again.

### Audio Dev cannot go online

`INTERNET` and `REQUEST_INSTALL_PACKAGES` are only in `src/stable/AndroidManifest.xml`. So it is Android that keeps Audio Dev offline, and not only a condition in the code.

### No address comes from an answer

Every address is made from a version of three numbers. Redirects are followed by hand, only to GitHub's storage, or from the latest release to its version.

### What is checked, in this order

1. The description is in the known form, and for this application ID, newer, and signed with the installed app's key. Otherwise nothing is downloaded.
2. The size and SHA-256 of the file are those of the description, and the `.sha256` file says the same.
3. Only then does Android read the APK: the application ID, the version's name and code, and exactly the installed app's certificates.

A file that fails, or whose download is cancelled, is deleted at once, and what an ended process has left when the app is opened next. The checksums come from the same place as the APK, so they
protect against damage. Against a forged release, the certificate does, and Android checks that again.

### Android installs

The APK goes to Android's installer with `ACTION_VIEW`, through a file provider that shares the updater's directory alone. The user confirms every update. A `PackageInstaller` session could
do later ones without asking, but an update ends the sound processing for a moment, and that should be the user's choice of time.

### The sound comes back by itself

An update ends the process, perhaps while music plays. The updater does not know the processing at all, so the setting stays on, and `StartReceiver` starts the service again after
`MY_PACKAGE_REPLACED` (ADR 0002). The effect stays on the player's session meanwhile. `DynamicsProcessingEffects` recognizes it, releases it and creates a new one, so that the player does not end up at full volume
([dsp-reference.md](../dsp-reference.md), "An effect outlives its app").

### A dialog that waits

A new version is announced once, by a dialog like in the owner's other apps. It waits until nothing has been touched for two seconds and no dialog and no profile window is open, and never comes up in Settings. A
notice on Tune would have moved the graph under the user's finger, and competed with the banners for their one place.

## Consequences

- The network permission shows in Android's app info. The README, the spec and the Updates page say what it is for.
- **The first real test is the update from the first release to the second.** Until then a fake GitHub stands in. That the volume holds was measured when Android ended the process, not with a real update.
- The updater in an installed app cannot be repaired from outside. If the repository is renamed, GitHub's redirects lead to an address that it refuses. So the last release
  under the old name has to know the new one.
- A build that is signed with another key is told that it cannot be updated from here, before anything is downloaded.
- If Audio goes to a store, that store's updates replace this one there.
