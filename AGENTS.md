# Swell — agent guide

Swell is a standalone, open-source native Android app that shapes the sound of other apps without root: AutoEq, a graphic
equalizer, band dynamics and per-connection profiles. Kotlin, Jetpack Compose with Material 3 Expressive, and Android's own
`DynamicsProcessing` and `Visualizer`.

Read `docs/spec.md` before building a feature: it says what v1 is and what is out of scope. Read `docs/decisions/` before
changing architecture. If the spec or a decision no longer holds, update it in the same change rather than working around it.

**If you orchestrate this project** instead of working on one task: at the start and after every compaction, when the
conversation begins with a summary, read `PLAYBOOK.md`, `throw-mcp.md` and your project's file in the `orchestrator`
repository beside this checkout before you do anything else.

## Layout

| Path | What lives there |
| --- | --- |
| `app` | The only module, `org.iloni.swell`. `src/main` has the app, `src/dev` what only Swell Dev has, `src/test` the unit tests. |
| `scripts` | `dev.sh` (every build command), `worktree.sh`, `build-memory.py`, the CI gate, and their tests (`scripts/tests`). |
| `foundation.json` | The files copied from `iiloni/foundation`, now `scripts/android-device.sh`. Never edit those here (`docs/rules/ci-releases.md`). |
| `tools` | `autoeq-sync`, which makes the committed AutoEq catalog. Its README says how to update that. |
| `branding` | The brand's sources, and what makes the launcher icons' drawables from them. |
| `docs` | `spec.md` (the product and its DSP), `releases.md`, `decisions/` (ADRs), `rules/` (below). |

The app's packages, each with one job, are listed in `docs/rules/app.md`.

## Rules for one area

**Before you change anything under a path below, read its rules file in `docs/rules/`**, whichever agent you are.

| Area | Paths | Rules in `docs/rules/` |
| --- | --- | --- |
| The app, its screens and their tests, and its brand | `app/src`, `branding` | `app.md` |
| Audio effects, sessions, the visualizer, AutoEq curves | `dsp`, `service`, `visualizer` and `autoeq` in the app's sources | `dsp.md` |
| Gradle, dependency versions, packaging, signing | any `*.gradle.kts`, `gradle`, `gradle.properties`, the ProGuard rules | `builds.md` |
| CI and scripts | `.github/workflows`, `scripts` | `ci-releases.md` |

Claude Code also loads these files by itself when it reads a matching file, through the `.claude/rules` symlink and each
file's `paths:`, but not when a shell command does.

## Names

| What | Value |
| --- | --- |
| Application ID | `org.iloni.swell` (Swell), `org.iloni.swell.dev` (Swell Dev) |
| Namespace | `org.iloni.swell` |
| Product flavors | `dev` (the default) and `stable`. There is no preview channel. |
| Environment variables | `SWELL_*` (`SWELL_VERSION_CODE`, `SWELL_VERSION_NAME`, `SWELL_TEST_SLOTS`, `SWELL_BUILD_MEMORY_MB`) |
| Version codes | 1,300,000,001 to 1,399,999,999, reserved for Swell |

## Commands

Always build through `./scripts/dev.sh` from the checkout you are working in. It sets `ANDROID_HOME` (default
`~/Android/Sdk`), checks for JDK 21 and queues heavy runs in a host-wide pool shared with the owner's other repos
(`WORKTREES.md`). A run also waits, for up to an hour, until there is memory for it. Do not wait for memory yourself first,
and give queued commands a long timeout or run them in the background.

- `./scripts/dev.sh check`: everything CI checks. **It must pass on GitHub for your PR's latest commit before you finish**,
  which runs it on every push. Run it here only for a failure there that targeted tests do not reproduce.
- **Before you push:** run the unit tests for what you changed (next), then `./scripts/dev.sh format`. Only taking in `main`
  needs neither.
- `./scripts/dev.sh test [class...]`: all unit tests, or those of the classes named by any part of their name, with
  `.method` for one test.
- `./scripts/dev.sh lint`: Android lint and the formatting check.
- `./scripts/dev.sh build [dev|stable] [debug|release]`: assemble an APK.
- `./scripts/dev.sh android --target <device>`: install Swell Dev on that device and open it. An agent has to give
  its whole serial: part of a name is for a person at a terminal, as it could match the owner's phone. `--static` installs the
  optimized `devRelease` in its place and keeps its data. It never queues.
- `python3 -I -m unittest discover -s scripts/tests`: the scripts' own tests, which `check` includes. They need no build.

What must never happen, as others build and test on the same machine and devices:

- Never install to, or send a command to, a physical device unless the owner asks: a connected phone is theirs.
- Never run `./gradlew` directly: it neither queues nor waits for memory, which is how the host runs out of it.
- Never stop Gradle daemons: `./gradlew --stop` ends other checkouts' builds.
- Never run Gradle's `connected*` or `install*` tasks: they act on every attached device, and can uninstall Swell Dev with
  its data.
- Never install a debug build under `org.iloni.swell`: that removes the installed app and its data.
- Keep large files out of `/tmp`, which can be RAM: use a directory under `~/.cache` and delete it when finished.

## Clean room

Swell is MIT-licensed, and stays so only if nobody copies code into it that is not.

- **Never copy or port GPL code**, not even a function or a table: other equalizer and rootless DSP apps are mostly GPL-3.0.
  Learn what they do, close the file, and write from Android's documentation and your own measurements.
- AOSP (Apache-2.0) may be read to learn how the platform's effects behave. Name the file in the ADR or comment that relies on it.
- Data and curves from `jaakkopasanen/AutoEq` (MIT) may be bundled with its license and attribution.
- A new dependency needs a license that MIT software can ship with: MIT, Apache-2.0 or BSD.
- Say in the PR which sources a DSP or session change was learned from.

## Conventions

- **This repository is public.** Keep secrets, private hostnames, Bluetooth addresses, serial numbers, personal details and
  private links out of it, including commits, fixtures, device logs and PR text.
- Use Conventional Commits: `<type>(<optional scope>): <description>`, for example `feat(dsp): snap cutoffs to FFT bins`.
- End every commit message with a `Co-Authored-By:` line naming the agent that made it, whichever one you are.
- Kotlin follows ktlint's official style (`.editorconfig`), with the Compose rules.
- Code has unit tests next to it (`app/src/test/kotlin`); use Robolectric for what depends on Android.
- Keep comments for the *why*; do not narrate the code.
- Versions live only in `gradle/libs.versions.toml`.

## What the owner's words mean

| The owner says | You do |
| --- | --- |
| "approved" or "merge" | Mark the PR ready, add `merge on pass` and merge once `validation` passes. No review first. |
| "review" | Request one repo-level AI review (the `ai review` label, cubic), deal with its findings and report back. Do not merge. |
| "review and merge" | The same review, then merge without asking again, unless a fix changes the look or behavior the owner approved. |
| "/code-review" | Run Claude's `/code-review`, never the repo-level review in its place, or the other way round. With "and merge", as above. |

- Changes the owner names in the same message come first. If it isn't clear whether "approved" means the PR or only one
  detail of it, ask.
- "Let me review it" is not a request for an AI review.

## Pull requests and CI

- New features and fixes go through a draft PR targeting `main`. Questions need no PR. Reuse the branch's PR if it has one.
- Work in the assigned checkout. If it is on `main`, create a feature branch there. Rename a placeholder branch (`t3/<id>`)
  to `<type>/<short-description>` before opening the PR.
- Give the PR a Conventional Commit title ending in the issue key, such as `feat(routing): bind a car (AUD-15)`, and fill
  `.github/pull_request_template.md`, `## Try it` included, for a reviewer who has not seen the conversation.
- Assign it to its creator (`--assignee @me`) and add the few existing labels that fit: `enhancement`, `bug`,
  `documentation`, `accessibility`, `maintenance`. Do not create labels.
- Before approval, `checks before approval` has CI's result. `validation`, which merging needs, is reported once
  `merge on pass` is on.
- `merge on pass` means the owner has approved functionality and design. Never add it without that approval.
- Once approved: mark the PR ready, add the label, and watch the latest commit's checks. If a fix changes the approved
  functionality or design, return the PR to draft, remove the label and ask again.
- When `validation` passes, squash-merge if nothing new on `main` touches your files or behavior. Otherwise merge `main` in,
  push, and let `validation` pass again.
- The task ends when the PR is merged, the primary checkout's `main` is updated and the worktree is removed. Report a failure
  that comes from `main`; do not fix it in an unrelated PR.

## Reviews

- **`/code-review high` has a standing approval.** Run it once, without asking, before handing over a draft that changes
  sessions, permissions or secrets; the Room schema or migrations; or CI and release workflows or the scripts they run.
  Documentation and test-only changes don't count. Say in the handoff what it found. It never approves the merge, and a
  second pass needs the owner to ask.
- **The repo-level AI review (cubic) runs only when the owner asks.** Its quota is very small: never apply `ai review` or
  post a `@cubic-dev-ai` request otherwise.

## Working in parallel

- Work in the checkout or worktree you are started in. Do not create or switch to others unless the user asks.
- Only one agent should change the Room schema at a time: versions are sequential and each needs a migration.
- When your work is committed and merged, finish with `./scripts/worktree.sh self-remove -y` from inside the worktree. It
  refuses to delete uncommitted work.

## Shipping

Nothing is released yet. Publishing anything, pushing tags, creating repository secrets and changing repository settings each
need the owner's specific approval. Never commit signing keys, and collect credentials only through private secret entry.

## Keeping this file small

Every session loads this file, so it changes only when a rule for every task does. `check` fails above 200 lines or 16 KB. A
rule for one area goes in `docs/rules/`. Nothing an agent needs may live only in one agent's folder, and `AGENTS.md` files are
not nested: not every agent loads one below the folder it starts in.
