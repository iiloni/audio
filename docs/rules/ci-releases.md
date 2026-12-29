---
paths:
  - ".github/workflows/**"
  - "scripts/**"
---

# CI, scripts and releases

## CI

- `ci.yml` has three jobs: `gate-name` decides what the gate reports as, `check` runs `./scripts/dev.sh check`, and the gate passes or
  fails (`scripts/ci-validation.sh`).

  | Check | When | What it means |
  | --- | --- | --- |
  | `checks before approval` | The PR has no `merge on pass` | The result of `check` |
  | `validation` | `merge on pass` is on, and on `main` | Merging needs it. `check` passed and the approval holds for the tested commit |

- The gate fails closed: a result that is skipped, cancelled or missing never passes. Removing `merge on pass` takes a pass back.
- A pull request that is retargeted to `main` gets its checks with the next push, or when `merge on pass` is added.
- A skipped job counts as a passed required check on GitHub, so never let one be named `validation`.
- Pin actions to a commit, with the version in a comment. Give a job only the permissions it needs, and never run a pull request's
  code with a secret or a write permission.

## Scripts

- `check` runs shellcheck and the tests in `scripts/tests`. A change to a script comes with one there.
- **The turn queue is a contract with every repo on the host** (`WORKTREES.md`): the directory, the lock files, their order and the line
  in a slot. Change it nowhere alone.
- **`foundation.json` lists the files copied from `iiloni/foundation`**, which the owner's other apps share, with the commit and each
  file's hash. Never edit one here: `check` fails (`scripts/tests/test_foundation.py`). Change it in Foundation, whose sync PRs bring
  it here. `scripts/android-device.sh` is the owner's one exception to sharing no code, so take no further file without their approval.
- Of `android-device.sh`, only the functions that `dev.sh android` calls work here. Its emulator half needs files that Swell does not take.
- `dev.sh build dev debug`, `dev.sh android --target <serial> [--static]` and `worktree.sh create|self-remove` are called by scripts outside
  this repository. Keep their form and what they print to those who wait.
- `dev.sh android` takes no slot and waits for no memory, and touches a device only by its serial (`ANDROID_SERIAL`) through `adb`.
- `build-memory.py` only looks. It never stops a daemon, whoever's it is.

## Releases

`docs/releases.md` describes them, and ADR 0003 has the reasons.

- **Never without the owner's specific approval:** running Tag release or Release, pushing a tag, changing `RELEASES_ENABLED`, a secret or a setting, and
  creating a signing key. Try signing with a throwaway key in a temporary directory.
- The names of the assets and the fields of `swell-release.json` are a contract with every installed app. Do not change them.
- Never rename or replace `release.yml`: its run number is in the version code.
- `release.py` runs with the runner's Python alone, and never tags or publishes. The job that creates the tag checks out no code.
- No action runs while the signing key is on the runner, and no job output contains the app's name, which could be part of a secret.
- Nothing runs the release workflows before a release does. `scripts/tests/test_release_workflows.py` runs those of their scripts that decide something: add yours.
