#!/usr/bin/env python3
"""Makes the app's AutoEq catalog, a filled Room database, from the results in jaakkopasanen/AutoEq (MIT).

See README.md next to this file. Needs Python 3.11 with SQLite's FTS4, and Git. Nothing of AutoEq's is run or checked out:
its files are read as data from Git's objects.
"""

import argparse
import dataclasses
import json
import os
import re
import sqlite3
import struct
import subprocess
import sys
import tempfile
import unicodedata
from pathlib import Path
from urllib.parse import unquote

UPSTREAM = "https://github.com/jaakkopasanen/AutoEq.git"
# The snapshot in the app. To move it, see README.md.
COMMIT = "7ae0f56d53074872b028649617a22bbb4232feb7"

ROOT = Path(__file__).resolve().parents[2]
SCHEMAS = ROOT / "app/schemas/org.iloni.audio.autoeq.AutoEqDatabase"
ASSETS = ROOT / "app/src/main/assets/autoeq"

RESULT = re.compile(r"results/(?P<source>[^/]+)/(?P<rig>[^/]+)/(?P<name>[^/]+)/(?P=name) GraphicEQ\.txt")
RIG_AND_TYPE = re.compile(r"(?:(?P<rig>.+) )?(?P<type>over-ear|in-ear|earbud)")
RECOMMENDED = re.compile(r"^- \[.*\]\(\./(?P<path>.+)\)$", re.MULTILINE)
POINT = re.compile(r"(\d+) (-?\d+)\.(\d)")

# How much of a name the index holds from one of its parts on. As SearchTerms.MAX_LENGTH in the app.
MAX_TERM = 24


class SyncError(Exception):
    """The input is not what this script knows how to read. Nothing is written then."""


@dataclasses.dataclass(frozen=True)
class Entry:
    name: str
    source: str
    rig: str | None
    type: str
    recommended: bool
    frequencies: tuple[int, ...]
    tenths_of_db: tuple[int, ...]


# --- Reading AutoEq --------------------------------------------------------------------------


def git(repo: Path, *args: str, stdin: bytes | None = None) -> bytes:
    return subprocess.run(["git", "-C", str(repo), *args], input=stdin, stdout=subprocess.PIPE, check=True).stdout


def fetch(repo: Path, commit: str, url: str = UPSTREAM) -> tuple[dict[str, bytes], str]:
    """The files this script reads from [commit], by path, and the commit's day. Downloads only those files."""
    if not (repo / "HEAD").exists():
        repo.mkdir(parents=True, exist_ok=True)
        git(repo, "init", "--quiet", "--bare")
        git(repo, "remote", "add", "origin", url)
        git(repo, "config", "remote.origin.promisor", "true")
        git(repo, "config", "remote.origin.partialCloneFilter", "blob:none")
    git(repo, "fetch", "--quiet", "--depth=1", "--filter=blob:none", "origin", commit)

    wanted = {}
    for line in git(repo, "ls-tree", "-r", "-z", "--full-tree", commit).decode().split("\0"):
        meta, _, path = line.partition("\t")
        if path in ("LICENSE", "results/README.md") or path.startswith("results/") and path.endswith("GraphicEQ.txt"):
            wanted[path] = meta.split()[2]

    # All at once: Git would otherwise ask for each one as it is read.
    ids = "\n".join(sorted(set(wanted.values()))).encode() + b"\n"
    git(repo, "-c", "fetch.negotiationAlgorithm=noop", "fetch", "--quiet", "--no-tags", "--no-write-fetch-head",
        "--filter=blob:none", "--stdin", "origin", stdin=ids)  # fmt: skip

    objects = git(repo, "cat-file", "--batch", stdin="\n".join(wanted.values()).encode() + b"\n")
    files, at = {}, 0
    for path in wanted:
        end = objects.index(b"\n", at)
        size = int(objects[at:end].split()[2])
        files[path] = objects[end + 1 : end + 1 + size]
        at = end + 1 + size + 1
    date = git(repo, "show", "--no-patch", "--format=%cs", commit).decode().strip()
    return files, date


def text_of(files: dict[str, bytes], path: str) -> str:
    try:
        return files[path].decode("utf-8")
    except KeyError:
        raise SyncError(f"{path} is missing") from None
    except UnicodeDecodeError as error:
        raise SyncError(f"{path} is not UTF-8: {error}") from None


def parse_curve(text: str) -> tuple[tuple[int, ...], tuple[int, ...]]:
    """The frequencies in Hz and the gains in tenths of a dB."""
    label, _, pairs = text.strip().partition(": ")
    if label != "GraphicEQ":
        raise SyncError("no GraphicEQ line")
    points = [(pair, POINT.fullmatch(pair)) for pair in pairs.split("; ")]
    for pair, match in points:
        if match is None:
            raise SyncError(f"not a frequency in whole Hz and a gain in tenths of a dB: {pair[:40]!r}")
    frequencies = tuple(int(match[1]) for _, match in points)
    # From the digits, as a float could round to the tenth next to it.
    gains = tuple(int(match[2] + match[3]) for _, match in points)
    if len(points) < 2 or any(a >= b for a, b in zip(frequencies, frequencies[1:])):
        raise SyncError("fewer than two points, or frequencies that do not ascend")
    if frequencies[0] < 1 or frequencies[-1] > 0x7FFF or max(map(abs, gains)) > 1000:
        raise SyncError("a frequency or gain is out of range")
    return frequencies, gains


def clean(name: str) -> str:
    """The name as it is shown: composed, and without invisible characters, which one has at its end."""
    visible = "".join(c for c in unicodedata.normalize("NFC", name) if unicodedata.category(c)[0] != "C")
    return " ".join(visible.split())


def read_entries(files: dict[str, bytes]) -> list[Entry]:
    """All results, in the order in which the app lists them."""
    # Without regard to case: one link in the list differs from the directory it means.
    recommended = {unquote(m["path"]).casefold() for m in RECOMMENDED.finditer(text_of(files, "results/README.md"))}
    entries, found = [], set()
    for path in sorted(files):
        if not path.endswith("GraphicEQ.txt"):
            continue
        match = RESULT.fullmatch(path)
        rig_and_type = match and RIG_AND_TYPE.fullmatch(match["rig"])
        if not rig_and_type:
            raise SyncError(f"{path} is not in a directory for a source, a rig and type, and a headphone")
        try:
            frequencies, gains = parse_curve(text_of(files, path))
        except SyncError as error:
            raise SyncError(f"{path}: {error}") from None
        link = "/".join((match["source"], match["rig"], match["name"])).casefold()
        if link in recommended:
            found.add(link)
        entries.append(
            Entry(
                name=clean(match["name"]),
                source=clean(match["source"]),
                rig=rig_and_type["rig"],
                type=rig_and_type["type"].replace("-", "_").upper(),
                recommended=link in recommended,
                frequencies=frequencies,
                tenths_of_db=gains,
            )
        )
    if not entries:
        raise SyncError("no results")
    if missing := sorted(recommended - found):
        raise SyncError(f"recommended, but not in the results: {missing[:5]}")
    if len({entry.frequencies for entry in entries}) > 1:
        raise SyncError("the results do not share one set of frequencies, which the catalog stores only once")
    names = {entry.name for entry in entries}
    picks = [entry.name for entry in entries if entry.recommended]
    if len(picks) != len(set(picks)) or set(picks) != names:
        raise SyncError("not every headphone has exactly one recommended result")
    entries.sort(key=lambda e: (not e.recommended, natural(e.name), e.name, e.source.casefold(), e.rig or "", e.type))
    if len({(e.name, e.source, e.rig, e.type) for e in entries}) != len(entries):
        raise SyncError("two results have the same name, source, rig and type")
    return entries


# --- Search ----------------------------------------------------------------------------------


def fold(text: str) -> str:
    """Lower case without accents. As SearchTerms.fold in the app."""
    decomposed = unicodedata.normalize("NFKD", text)
    return "".join(c for c in decomposed if unicodedata.category(c) != "Mn").lower().replace("ø", "o")


def natural(name: str) -> list[tuple[int, int, str]]:
    """Sorts HD 58 before HD 600."""
    parts = re.findall(r"\d+|\D+", fold(name))
    return [(0, int(part), "") if part.isdecimal() else (1, 0, part) for part in parts]


def search_terms(text: str) -> list[str]:
    """[text] from the start of each of its parts, squeezed. SearchTerms in the app explains why."""
    # The parts of WF-1000XM4 and QuietComfort: a change between letters and digits, or to upper case, begins one too.
    parts = re.findall(r"[^\W\d_]+|\d+", re.sub(r"([a-zß-öø-ÿ])([A-ZÀ-ÖØ-Þ])", r"\1 \2", unicodedata.normalize("NFC", text)))
    folded = [fold(part) for part in parts]
    return list(dict.fromkeys("".join(folded[start:])[:MAX_TERM] for start in range(len(folded))))


# --- Writing the database --------------------------------------------------------------------


def latest_schema(directory: Path) -> dict:
    """What Room exported for the newest version of AutoEqDatabase."""
    exported = sorted(directory.glob("*.json"), key=lambda path: int(path.stem))
    if not exported:
        raise SyncError(f"no exported schema in {directory}: build the app first")
    return json.loads(exported[-1].read_text(encoding="utf-8"))["database"]


def shorts(values: tuple[int, ...]) -> bytes:
    return struct.pack(f"<{len(values)}h", *values)


def write_catalog(path: Path, entries: list[Entry], schema: dict, commit: str, date: str) -> None:
    sources = sorted({(e.source, e.rig) for e in entries}, key=lambda s: (s[0].casefold(), s[1] or ""))
    source_ids = {source: number for number, source in enumerate(sources, 1)}
    database = sqlite3.connect(path, isolation_level=None)
    try:
        database.execute("PRAGMA page_size = 4096")
        database.execute("PRAGMA journal_mode = OFF")
        database.execute("BEGIN")
        # Room's own statements, so that it finds exactly the tables it expects.
        for entity in schema["entities"]:
            database.execute(entity["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
        for query in schema["setupQueries"]:
            database.execute(query)
        database.executemany(
            "INSERT INTO sources (id, name, rig) VALUES (?, ?, ?)",
            [(number, name, rig) for (name, rig), number in source_ids.items()],
        )
        for number, e in enumerate(entries, 1):
            database.execute(
                "INSERT INTO entries (id, name, sourceId, type, recommended) VALUES (?, ?, ?, ?, ?)",
                (number, e.name, source_ids[e.source, e.rig], e.type, e.recommended),
            )
            database.execute("INSERT INTO curves (entryId, gainsTenthsDb) VALUES (?, ?)", (number, shorts(e.tenths_of_db)))
            details = [term for text in (e.source, e.rig or "", e.type.replace("_", " ")) for term in search_terms(text)]
            database.execute(
                "INSERT INTO search (rowid, name, details) VALUES (?, ?, ?)",
                (number, " ".join(search_terms(e.name)), " ".join(details)),
            )
        database.execute(
            "INSERT INTO snapshot (id, upstreamCommit, upstreamDate, frequenciesHz) VALUES (1, ?, ?, ?)",
            (commit, date, shorts(entries[0].frequencies)),
        )
        database.execute("INSERT INTO search (search) VALUES ('optimize')")
        database.execute(f"PRAGMA user_version = {int(schema['version'])}")
        database.execute("COMMIT")
        database.execute("VACUUM")
        if (result := database.execute("PRAGMA integrity_check").fetchone()[0]) != "ok":
            raise SyncError(f"SQLite finds the new catalog damaged: {result}")
    finally:
        database.close()
    # The header notes which version of SQLite wrote the file, and nothing reads it: that alone must not make another file.
    with path.open("r+b") as file:
        file.seek(96)
        file.write(struct.pack(">I", 3_039_000))


def version_of(catalog: bytes) -> int:
    return struct.unpack(">I", catalog[60:64])[0]


def install(new: bytes, catalog: Path, replace: bool) -> bool:
    """Puts the catalog in its place, and says whether that changed anything."""
    old = catalog.read_bytes() if catalog.exists() else None
    if old == new:
        return False
    # An installed app keeps its copy until the version is higher.
    if old is not None and version_of(new) <= version_of(old) and not replace:
        raise SyncError(
            f"the catalog changes, but is still version {version_of(new)}, so installed apps would keep the old one. Raise "
            "AutoEqDatabase.VERSION and build the app, or pass --replace if this version was never merged."
        )
    catalog.parent.mkdir(parents=True, exist_ok=True)
    unfinished = catalog.with_suffix(".tmp")
    unfinished.write_bytes(new)
    os.replace(unfinished, catalog)
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--cache", type=Path, default=Path.home() / ".cache/autoeq-sync", help="where to keep the download")
    parser.add_argument("--replace", action="store_true", help="replace a catalog of the same version")
    args = parser.parse_args()
    try:
        files, date = fetch(args.cache, COMMIT)
        entries = read_entries(files)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "catalog.db"
            write_catalog(path, entries, latest_schema(SCHEMAS), COMMIT, date)
            new = path.read_bytes()
        changed = install(new, ASSETS / "catalog.db", args.replace)
        (ASSETS / "LICENSE").write_bytes(files["LICENSE"])
    except SyncError as error:
        print(f"autoeq-sync: {error}", file=sys.stderr)
        return 1
    print(
        f"{len(entries)} curves of {sum(e.recommended for e in entries)} headphones, from {len({e.source for e in entries})} "
        f"sources ({len({(e.source, e.rig) for e in entries})} with their rigs), {len(new) / 1e6:.1f} MB, "
        f"{'written' if changed else 'unchanged'}. AutoEq {COMMIT[:12]} of {date}."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
