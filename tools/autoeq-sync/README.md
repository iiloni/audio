# autoeq-sync

Makes the AutoEq catalog that Swell bundles, `app/src/main/assets/autoeq/catalog.db`, from every `GraphicEQ.txt` in the results of
[jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq) (MIT), whatever the source or rig.

```bash
python3 -I tools/autoeq-sync/autoeq_sync.py
```

It needs Git and Python 3.11 or newer, whose SQLite must have FTS4, and downloads about 20 MB to `~/.cache/autoeq-sync` (`--cache` for another
place), which can be deleted afterwards. The upstream commit is pinned in the script, and the same commit and schema give the same file.

**The catalog is committed,** so neither a build nor CI downloads AutoEq or runs this script. Run it only to update the catalog, and not more often
than that is worth: each version stays in the repository's history.

## Updating it

1. Set `COMMIT` in `autoeq_sync.py` to the new upstream commit.
2. Raise `AutoEqDatabase.VERSION`, also if the tables stay the same: an installed app replaces its copy only for a higher version. There is no
   migration to write.
3. `./scripts/dev.sh build`, which exports the schema to `app/schemas`. The script makes the tables from the newest one there.
4. Run the script. It prints what the catalog has now: put the new commit, date and counts in `AutoEqCatalogTest`, then run
   `./scripts/dev.sh test AutoEq`.
5. If AutoEq's `LICENSE` changed, copy it to `THIRD_PARTY_LICENSES` too. Commit all of it together.

The script stops, and writes nothing, when AutoEq's files are not as it expects, such as curves on different frequencies, or a recommended result that
does not exist. Its tests are in `scripts/tests/test_autoeq_sync.py`, which `./scripts/dev.sh check` runs.
