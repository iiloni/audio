# 0003: Releases and updates

- Status: accepted. Publishing is off until the owner has done the one-time setup
- Date: 2026-12-28

## Context

Audio is not in a store, so it needs signed releases, and a way for installed apps to learn of a new one. The owner's other native app, Fetch, has a pipeline
on GitHub Releases that works, and an updater that reads it. Audio is much smaller: one channel, one APK of about 5 MB, one CI job.

## Decisions

### Fetch's pipeline, without what Audio has no use for

The two workflows, the assets, the description and the checks are adapted from Fetch, which is the owner's own code under MIT. There is no preview to promote, no APK for each
processor type, and no end-to-end test to wait for.

### One universal APK

The native libraries in it are a few small ones of AndroidX. An APK for each processor type would save next to nothing, and make the updater and Obtainium choose.

### The version code is the run number of the Release workflow

1,300,000,000 plus the run number always rises, needs no commit to raise it, and stays in the range reserved for Audio. The price is that `release.yml` may never be
renamed or replaced, and that a fix for an older version would get a higher code than a newer version that is
already out. So there are no such fixes: Release refuses a version, or a code, that is not above all published ones.

### A commit is tagged only after CI has passed for it

Tags are never moved or reused, so a tag on a commit that fails uses up its version. (One whose release build fails still does: building it twice each time costs more than a skipped number.) Tag release therefore waits for `check` and `validation` on `main` first. Fetch
tags at once, and lets Release start CI where it is missing. Here nothing starts CI: every merge has its own run, and one that failed or was cancelled is for a person to look at.

### Off means red

Without `RELEASES_ENABLED` or one of the secrets, both workflows fail at the start and say what is missing. A green run that has published nothing would hide it.

### The APK is judged by what is in it

Package, version, signature and whether it is debuggable are read from the APK. R8's marker in its code shows that it was optimized, which a file name would not.

### The app updates itself

It reads `swell-release.json` from GitHub and hands the APK to Android's installer, as Fetch does. That is built separately. This record and [releases.md](../releases.md)
settle only what it can rely on.

## Consequences

- `main` takes only squash merges of pull requests with `validation` passed, and the workflows never push to it. Still, whoever can write to the repository
  can release: they can push a tag, and the key is a repository secret. So a tag ruleset and a review of changes to the workflows matter.
- The names of the assets and the fields of the description cannot change without locking out installed apps.
- The first release will be the first real run. Until then the scripts are covered by tests, and the build and the checks were tried with a throwaway key.
- If Audio goes to a store, that store's updates replace its own there.
