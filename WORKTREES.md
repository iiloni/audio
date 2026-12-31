# Parallel development with Git worktrees

Swell is a native Gradle project, so a checkout needs no running services: each worktree builds into its own `build/`
directories and shares Gradle's caches in `~/.gradle`. Several agents can work side by side, each in its own worktree.

## Taking turns

Builds from several checkouts at once exhaust a machine, so `./scripts/dev.sh check`, `test`, `lint` and `build` take turns, one at a time
per worktree and a few at a time per host. The host's slots are shared with the owner's other repos, and how they are shared is a contract
between all of them.

- **Where:** `$DEV_TURN_DIR`, by default `dev-turn-slots-<uid>` under `$XDG_RUNTIME_DIR`, else `$TMPDIR` or `/tmp`.
- **Locks,** in the order in which a run takes them:

  | Lock | Held | What for |
  | --- | --- | --- |
  | `swell-turn.lock` in the worktree's Git directory | Until the run ends | One run per worktree |
  | `queue.lock` | Until the run has its slot | Whoever has it is next, so nobody overtakes |
  | `slot-<n>.lock` | Until the run ends | The slot. Its line says what runs, where and since when |
  | `swell-build.lock` in the worktree's Git directory | Until the run ends | One build per worktree, `android` included |

- **How many:** a quarter of the logical CPUs, up to four, with at least 12 of them and 24 GiB of RAM; otherwise one. `DEV_TEST_SLOTS` sets it for
  every repo, and `SWELL_TEST_SLOTS`, which wins, for Swell.
- Exiting releases everything. Never delete a lock file. Without `flock`, the commands run at once.

`android` takes no slot and waits for no memory: whoever runs it is waiting to try the app. It waits only for a build in progress in the
same worktree, and gives that lock back before it installs. `format` does not queue either.

## Installing on a device

`./scripts/dev.sh android` installs Swell Dev on one device and opens it.

- **Which device:** the one that `--target` or `ANDROID_SERIAL` names. An agent has to give the whole serial, as part of a
  name can match the connected phone, which is usually the owner's. A person at a terminal can also give the start of a serial or part
  of the model's name. Without a name, they get the only phone or tablet, or are asked, and an agent gets an error. Nobody is given an
  emulator unasked, because it usually belongs to an agent.
- **What it sends:** only what differs from the build on the device, or the whole app if that fails or the two differ too much. For a device
  connected as `<ip>:<port>` it says how much has arrived.
- **If it fails:** a refused install keeps the app that was there, with its data. An app that is installed but does not open is
  reported, and the command still succeeds.

This is `scripts/android-device.sh`, one of the files that `foundation.json` lists: copies from `iiloni/foundation`, never edited here.

With `--watch`, which is `dev.sh`'s own, it keeps running, and builds, installs and opens the app again each time a file that goes into Swell
Dev is saved, until Ctrl+C. It keeps the device it began with. A failed build or install is reported, and an app that the device already has is
not installed again. It holds no lock while it waits for a save, so it can stay open. It needs `inotifywait` (`inotify-tools`), and does not
go with `--static`.

## Memory

A run also waits until there is memory for its build (`scripts/build-memory.py`).

| Run | Set aside | Waits for |
| --- | --- | --- |
| Light: `build <channel> debug`, or `test` with names; without further Gradle options | 6 GB | 9 GB |
| Heavy: all others | 9 GB | 10 GB |

A machine with less than twice that makes do with half of its memory. These are the numbers of Fetch, the owner's other native app, whose
builds have the same JVM options; the host keeps 9 GB free for either.

- **What counts:** what is available, and what an idle Gradle daemon holds that the run will be given.
- **What is set aside:** what other builds of Swell and Fetch may still grow by, and Fetch's emulator while it has its turn.
- **Where it waits:** before it joins the queue, so that other repos pass. When it is given a slot it looks again, and gives the slot back
  if the memory is gone.
- **How long:** it says what is missing at once and every five minutes, and gives up after an hour.
- `SWELL_BUILD_MEMORY_MB` replaces the 9 or 10 GB, and 0 turns the check off. There is none on GitHub, or without `/proc/meminfo` or `python3`.

`./gradlew` bypasses the queue and the wait for memory, so do not run it directly. Nor stop Gradle's daemons, which other
worktrees and Fetch share: an idle one ends by itself after 20 minutes.

## Create a worktree

Agents work in the checkout or worktree they are started in, and create or switch to another only when the user asks. From any checkout:

```bash
./scripts/worktree.sh create feat/band-dynamics
./scripts/worktree.sh create feat/band-dynamics ../somewhere-else
```

The default place is beside the primary checkout: `swell-feat-band-dynamics` next to `swell`. The branch may exist here, or on `origin` as
last fetched; otherwise it is created from `HEAD`. Uncommitted changes are not carried over. `./scripts/worktree.sh list` shows every worktree.

## Remove a worktree

From another checkout, or from inside the worktree as an agent's last command:

```bash
./scripts/worktree.sh remove feat/band-dynamics [-y] [--delete-branch] [--strict]
./scripts/worktree.sh self-remove -y [--delete-branch]
```

It refuses the primary checkout and any worktree with uncommitted changes, untracked files or unexpected ignored files. Build output and
caches are disposable, but local configuration and signing material (`local.properties`, `.idea/`, keystores) block the removal until moved.
`--strict` refuses build output too. Without `-y` it asks first. The branch stays unless `--delete-branch` is given, which never deletes unmerged
work. `self-remove` runs the primary checkout's copy of the script, so update its `main` first.

## Parallel schema changes

Room versions are sequential and each needs a migration and an exported schema in `app/schemas`, so two branches that each raise the
version will conflict. Let one agent own schema changes at a time. If two branches both raise it, merge the first, then bring the second
up to date, renumber its version and migration, and export its schema again.
