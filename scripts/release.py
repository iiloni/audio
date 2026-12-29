#!/usr/bin/env python3
"""Audio's release helper: versions, release notes, the wait for CI, and the checks of the APK.

The release workflows (.github/workflows/{tag-release,release}.yml) run it with the runner's Python 3 and
nothing else installed. docs/releases.md describes them, and the assets that the self-updater and
Obtainium rely on. It never creates or pushes a tag, and never publishes anything.

    release.py next-tag <major|minor|patch>    the tag that Tag release would create for HEAD
    release.py changelog [vX.Y.Z]              a release's notes, or the changes since the last one
    release.py metadata                        (workflow: GITHUB_REF_NAME, GITHUB_RUN_NUMBER)
    release.py require-newest                  (workflow: GITHUB_REPOSITORY, RELEASE_TAG, SWELL_VERSION_CODE)
    release.py wait-for-ci                     (workflow: GITHUB_REPOSITORY, GITHUB_SHA, DEFAULT_BRANCH)
    release.py require-tag                     (workflow: GITHUB_REPOSITORY, GITHUB_SHA, RELEASE_TAG)
    release.py keytool-sha256                  the fingerprint that `keytool -list -v` prints, from stdin
    release.py package --version V --version-code N --apk-dir D --out D --build-tools D --cert-sha256 HEX
                                               (workflow: GITHUB_SHA)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
import zipfile
from pathlib import Path
from typing import Callable, Iterable

APPLICATION_ID = "org.iloni.swell"
CHANNEL = "stable"
VARIANT = "stableRelease"
# 1,300,000,000 plus the Release workflow's run number (ADR 0003). app/build.gradle.kts has the same range.
VERSION_CODE_BASE = 1_300_000_000
MAX_RUN_NUMBER = 99_999_999
MANIFEST_NAME = "swell-release.json"
MANIFEST_SCHEMA_VERSION = 1
CI_WORKFLOW = "ci.yml"
# The jobs of ci.yml that must have passed on a commit of main.
REQUIRED_CI_JOBS = ("check", "validation")

Version = tuple[int, int, int]

TAG_PATTERN = re.compile(r"v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)")
REPOSITORY_PATTERN = re.compile(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
SHA_PATTERN = re.compile(r"[0-9a-f]{40}")
BRANCH_PATTERN = re.compile(r"[A-Za-z0-9._/-]{1,255}")


class ReleaseError(Exception):
    """An input or a state that must stop the release, with a message for its log."""


# --- Versions and tags ---------------------------------------------------------------------------


def parse_tag(tag: object) -> Version:
    match = TAG_PATTERN.fullmatch(tag) if isinstance(tag, str) and len(tag) <= 64 else None
    if not match:
        raise ReleaseError(f"{tag!r} is not a release tag. Use vMAJOR.MINOR.PATCH, such as v0.1.0.")
    return int(match[1]), int(match[2]), int(match[3])


def is_release_tag(tag: object) -> bool:
    try:
        parse_tag(tag)
    except ReleaseError:
        return False
    return True


def release_tags(tags: Iterable[str]) -> list[str]:
    """The release tags among [tags], lowest version first."""
    return sorted(filter(is_release_tag, tags), key=parse_tag)


def next_tag(tags: Iterable[str], bump: str) -> str:
    major, minor, patch = parse_tag((release_tags(tags) or ["v0.0.0"])[-1])
    bumped = {"major": (major + 1, 0, 0), "minor": (major, minor + 1, 0), "patch": (major, minor, patch + 1)}
    if bump not in bumped:
        raise ReleaseError("The version bump must be major, minor or patch.")
    tag = "v" + ".".join(map(str, bumped[bump]))
    parse_tag(tag)
    return tag


def require_newest(tag: str, code: int, releases: list[dict], published_code: Callable[[dict], int]) -> bool:
    """Fails unless both the version and its code are higher than all that are published, so that every
    installed app can update to it. Returns whether [tag] has a draft already."""
    published = [release for release in releases if not release["draft"] and is_release_tag(release["tag_name"])]
    if published:
        newest = max(published, key=lambda release: parse_tag(release["tag_name"]))
        name = newest["tag_name"]
        if any(release["tag_name"] == tag for release in published):
            raise ReleaseError(f"{tag} is already published, and is never overwritten. Release a new version.")
        if parse_tag(tag) < parse_tag(name):
            raise ReleaseError(f"{name} is already published, and Android would refuse to update {tag} to it.")
        # As this has held for each release before, the newest one has the highest code.
        highest = published_code(newest)
        if code <= highest:
            raise ReleaseError(
                f"Version code {code} is not above that of {name} ({highest}). "
                f"Do not run this run again: start Release anew on {tag}, which gives it a higher one."
            )
    return any(release["draft"] and release["tag_name"] == tag for release in releases)


def version_code(run_number: object) -> int:
    if not isinstance(run_number, str) or not re.fullmatch(r"[1-9][0-9]*", run_number):
        raise ReleaseError("GITHUB_RUN_NUMBER must be a positive integer.")
    if int(run_number) > MAX_RUN_NUMBER:
        raise ReleaseError(f"Run {run_number} is past {MAX_RUN_NUMBER}: Audio's version codes are used up.")
    return VERSION_CODE_BASE + int(run_number)


def write_outputs(**values: object) -> None:
    """Prints a workflow step's outputs, and sets them on GitHub."""
    lines = "".join(f"{key}={str(value).lower() if isinstance(value, bool) else value}\n" for key, value in values.items())
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            output.write(lines)
    sys.stdout.write(lines)


# --- Git -----------------------------------------------------------------------------------------


def git(cwd: Path | str, *args: str) -> str:
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True).stdout.strip()


def reachable_tags(cwd: Path | str, commit: str) -> list[str]:
    return release_tags(git(cwd, "tag", "--merged", commit).splitlines())


def require_history(cwd: Path | str) -> None:
    """Without all of it, the last release would seem to be missing."""
    if git(cwd, "rev-parse", "--is-shallow-repository") == "true":
        raise ReleaseError("This needs the full history; fetch it with git fetch --unshallow --tags.")


def next_tag_for_head(cwd: Path | str, bump: str) -> str:
    require_history(cwd)
    reachable, every = reachable_tags(cwd, "HEAD"), release_tags(git(cwd, "tag").splitlines())
    # As when an old run is run again after a later commit was released.
    if reachable[-1:] != every[-1:]:
        raise ReleaseError(f"{every[-1]} is on a commit that this one does not contain. Release a newer commit.")
    here = release_tags(git(cwd, "tag", "--points-at", "HEAD").splitlines())
    if here:
        raise ReleaseError(f"This commit is {here[-1]} already. If that is not published, run Release on it.")
    return next_tag(reachable, bump)


# --- Release notes -------------------------------------------------------------------------------

SECTIONS = (
    ("breaking", "Breaking changes"),
    ("feat", "Features"),
    ("fix", "Fixes"),
    ("perf", "Performance"),
    ("other", "Other changes"),
)
CONVENTIONAL_SUBJECT = re.compile(r"(?P<type>[A-Za-z]+)(?:\((?P<scope>[^()]+)\))?(?P<bang>!)?: (?P<description>\S.*)")
PR_SUFFIX = re.compile(r"\s+\(#([0-9]+)\)$")
# The issue a title ends in, whose tracker is not public.
ISSUE_SUFFIX = re.compile(r"\s+\([A-Z]+-[0-9]+(?:, [A-Z]+-[0-9]+)*\)$")
BREAKING_FOOTER = re.compile(r"^BREAKING[ -]CHANGE: ", re.MULTILINE)


def inline(text: str) -> str:
    """Commit text as plain Markdown. Outside code spans, `<` would start HTML, a bracket a link or an image,
    and `@name` (an annotation such as `@Composable`) would notify whoever has that GitHub account."""
    entities = {"<": "&lt;", "&": "&amp;"}

    def escape(match: re.Match) -> str:
        found = match[0]
        if found in entities:
            return entities[found]
        if found.startswith("@"):
            return f"`{found}`"
        return "\\" + found if len(found) == 1 else found

    return re.sub(r"(`+)[^`]*\1|[<&\[\]*_~\\]|(?<![\w`])@[A-Za-z0-9][\w-]*(?:/[\w-]+)?", escape, text)


def note(commit: str, subject: str, body: str, github: str) -> tuple[str, str]:
    """The section a commit belongs to, and its line there."""
    pr = PR_SUFFIX.search(subject)
    title = ISSUE_SUFFIX.sub("", subject[: pr.start()] if pr else subject)
    link = f"[#{pr[1]}]({github}/pull/{pr[1]})" if pr else f"[{commit[:7]}]({github}/commit/{commit})"
    parts = CONVENTIONAL_SUBJECT.fullmatch(title)
    kind = parts["type"].lower() if parts else None
    section = kind if kind in ("feat", "fix", "perf") else "other"
    if (parts and parts["bang"]) or BREAKING_FOOTER.search(body):
        section = "breaking"
    if not parts or section == "other":
        text = inline(title)
    else:
        text = f"**{inline(parts['scope'])}:** " if parts["scope"] else ""
        text += inline(parts["description"])
    return section, f"- {text} ({link})"


def changelog(cwd: Path | str, repository: str, tag: str | None) -> str:
    """The notes of the release [tag], or of what HEAD has that no release does."""
    require_history(cwd)
    if tag is not None:
        parse_tag(tag)
        if not git(cwd, "tag", "--list", tag):
            raise ReleaseError(f"There is no tag {tag} here; fetch the tags first.")
    target = f"refs/tags/{tag}" if tag else "HEAD"
    earlier = [other for other in reachable_tags(cwd, target) if tag is None or parse_tag(other) < parse_tag(tag)]
    previous = earlier[-1] if earlier else None
    # Merge commits repeat what the commits they bring in say.
    span = f"refs/tags/{previous}..{target}" if previous else target
    log = git(cwd, "log", "--no-merges", "--format=%H%x00%s%x00%b%x1e", span, "--")

    github = f"https://github.com/{repository}"
    sections: dict[str, list[str]] = {}
    for record in log.split("\x1e"):
        if record.strip():
            section, line = note(*record.strip().split("\0"), github)
            sections.setdefault(section, []).append(line)

    if previous:
        since = f"[{previous[1:]}]({github}/releases/tag/{previous})"
        lines = [f"{'Changes' if tag else 'Unreleased changes'} since {since}.", ""]
    else:
        lines = ["First release." if tag else "Unreleased changes.", ""]
    for key, title in SECTIONS:
        entries = sections.get(key, [])
        if entries and key == "other":
            summary = f"<details><summary>{title} ({len(entries)})</summary>"
            lines += [summary, "", *entries, "", "</details>", ""]
        elif entries:
            lines += [f"### {title}", "", *entries, ""]
    head = tag or git(cwd, "rev-parse", "HEAD")
    changes = f"compare/{previous}...{head}" if previous else f"commits/{head}"
    return "\n".join([*lines, f"**Full changelog:** {github}/{changes}", ""])


def default_repository(cwd: Path | str) -> str:
    if os.environ.get("GITHUB_REPOSITORY"):
        return required_env("GITHUB_REPOSITORY", REPOSITORY_PATTERN)
    remote = subprocess.run(["git", "remote", "get-url", "origin"], cwd=cwd, capture_output=True, text=True).stdout
    match = re.search(r"github\.com[:/]([\w.-]+/[\w.-]+?)(?:\.git)?\s*$", remote)
    if not match:
        raise ReleaseError("Cannot tell the GitHub repository from origin; set GITHUB_REPOSITORY.")
    return match[1]


# --- GitHub --------------------------------------------------------------------------------------


def required_env(name: str, pattern: re.Pattern) -> str:
    value = os.environ.get(name, "")
    if not pattern.fullmatch(value):
        raise ReleaseError(f"{name} is missing or malformed.")
    return value


def gh_api(*args: str) -> object:
    result = subprocess.run(["gh", "api", *args], check=True, capture_output=True, text=True, timeout=60)
    return json.loads(result.stdout)


def has_passed(result: dict) -> bool:
    return result.get("status") == "completed" and result.get("conclusion") == "success"


def runs_on(sha: str, runs: Iterable[dict], branch: str) -> list[dict]:
    """CI's runs of [sha] on the default branch, newest first. A pull request's run never counts: it tests a
    merge that may differ from what came to be on main."""
    found = [
        run
        for run in runs
        if run["head_sha"] == sha
        and run["head_branch"] == branch
        and run["path"] == f".github/workflows/{CI_WORKFLOW}"
        and run["event"] in ("push", "workflow_dispatch")
    ]
    return sorted(found, key=lambda run: run["id"], reverse=True)


def wait_for_ci(
    sha: str,
    runs: Callable[[], list[dict]],
    jobs: Callable[[int], list[dict]],
    branch: str = "main",
    now: Callable[[], float] = time.monotonic,
    sleep: Callable[[float], None] = time.sleep,
    timeout: float = 60 * 60,
    until_seen: float = 5 * 60,
) -> str:
    """Waits until CI has passed for [sha] on [branch], and returns that run's address. Every merge starts a
    run, so nothing here does: one that failed or was cancelled is for a person to look at and run again."""
    started, unanswered = now(), 0
    while now() - started < timeout:
        try:
            found = runs_on(sha, runs(), branch)
            for run in found:
                if has_passed(run):
                    passed = {job["name"] for job in jobs(run["id"]) if has_passed(job)}
                    if passed.issuperset(REQUIRED_CI_JOBS):
                        return run["html_url"]
            unanswered = 0
        except (subprocess.SubprocessError, ValueError, KeyError, TypeError) as error:
            # A wait this long is not to end over one bad answer.
            unanswered += 1
            if unanswered == 5:
                raise ReleaseError(f"GitHub does not answer about CI: {error}") from error
        else:
            if found and all(run["status"] == "completed" for run in found):
                raise ReleaseError(f"CI has not passed for {sha}. Run it again until it does: {found[0]['html_url']}")
            if not found and now() - started >= until_seen:
                raise ReleaseError(f"CI has no run for {sha} on {branch}.")
        sleep(20)
    raise ReleaseError(f"Timed out waiting for CI on {sha}. Let it finish, then run this again.")


def wait_for_ci_command() -> None:
    repository = required_env("GITHUB_REPOSITORY", REPOSITORY_PATTERN)
    sha = required_env("GITHUB_SHA", SHA_PATTERN)
    branch = required_env("DEFAULT_BRANCH", BRANCH_PATTERN)
    actions = f"repos/{repository}/actions"

    def runs() -> list[dict]:
        pages = gh_api("--paginate", "--slurp", f"{actions}/workflows/{CI_WORKFLOW}/runs?head_sha={sha}&per_page=100")
        return [run for page in pages for run in page["workflow_runs"]]

    def jobs(run_id: int) -> list[dict]:
        # Of every attempt: running only the failed jobs again keeps the others' earlier results.
        pages = gh_api("--paginate", "--slurp", f"{actions}/runs/{run_id}/jobs?filter=all&per_page=100")
        return [job for page in pages for job in page["jobs"]]

    print(f"Waiting for CI on {sha}.", flush=True)
    print(f"CI has passed: {wait_for_ci(sha, runs, jobs, branch)}")


def require_newest_command() -> None:
    repository = required_env("GITHUB_REPOSITORY", REPOSITORY_PATTERN)
    tag = required_env("RELEASE_TAG", TAG_PATTERN)
    code = int(required_env("SWELL_VERSION_CODE", re.compile(r"[0-9]{1,10}")))
    pages = gh_api("--paginate", "--slurp", f"repos/{repository}/releases?per_page=100")

    def published_code(release: dict) -> int:
        for asset in release["assets"]:
            if asset["name"] == MANIFEST_NAME:
                address = f"repos/{repository}/releases/assets/{asset['id']}"
                return int(gh_api("-H", "Accept: application/octet-stream", address)["versionCode"])
        raise ReleaseError(f"The release {release['tag_name']} has no {MANIFEST_NAME}.")

    write_outputs(draft=require_newest(tag, code, [release for page in pages for release in page], published_code))


def require_tag_command() -> None:
    """Fails unless the tag still names the commit that this run has built. Only a tag ruleset covers the
    moments between this and the next step."""
    repository = required_env("GITHUB_REPOSITORY", REPOSITORY_PATTERN)
    sha = required_env("GITHUB_SHA", SHA_PATTERN)
    tag = required_env("RELEASE_TAG", TAG_PATTERN)
    target = gh_api(f"repos/{repository}/git/ref/tags/{tag}")["object"]
    # An annotated tag names a tag object, which names the commit.
    if target["type"] == "tag":
        target = gh_api(f"repos/{repository}/git/tags/{target['sha']}")["object"]
    if (target["type"], target["sha"]) != ("commit", sha):
        raise ReleaseError(f"{tag} no longer names {sha}, the commit that was built. Release a new version.")


# --- The APK -------------------------------------------------------------------------------------


def normalize_sha256(value: str) -> str:
    digest = value.replace(":", "").strip().lower()
    if not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise ReleaseError("Expected the SHA-256 digest of a certificate.")
    return digest


def parse_keytool_sha256(text: str) -> str:
    found = re.findall(r"^\s*SHA256:\s*([0-9A-Fa-f:]{95})\s*$", text, re.MULTILINE)
    if len(found) != 1:
        raise ReleaseError("keytool printed no single SHA-256 fingerprint. Check the key's alias and password.")
    return normalize_sha256(found[0])


def find_apk(directory: Path, version: str, code: int) -> Path:
    """The one APK that Gradle says it has built for the stableRelease variant."""
    metadata = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    variant = (metadata["variantName"], metadata["applicationId"])
    if variant != (VARIANT, APPLICATION_ID):
        raise ReleaseError(f"Gradle built {variant[0]} of {variant[1]}, not {VARIANT} of {APPLICATION_ID}.")
    elements = metadata["elements"]
    if len(elements) != 1 or elements[0]["filters"]:
        raise ReleaseError("Gradle built several APKs, not a universal one.")
    if (elements[0]["versionName"], elements[0]["versionCode"]) != (version, code):
        raise ReleaseError(f"Gradle did not build version {version} ({code}).")
    return directory / Path(elements[0]["outputFile"]).name


def verify_badging(badging: str, version: str, code: int) -> None:
    """[badging] is what `aapt2 dump badging` prints."""
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']*)'", badging, re.MULTILINE)
    if not package:
        raise ReleaseError("aapt2 found no package in the APK.")
    if package[1] != APPLICATION_ID:
        raise ReleaseError(f"The APK is {package[1]}, not {APPLICATION_ID}.")
    if (package[3], int(package[2])) != (version, code):
        raise ReleaseError(f"The APK is version {package[3]} ({package[2]}), not {version} ({code}).")
    if re.search(r"^application-debuggable\b", badging, re.MULTILINE):
        raise ReleaseError("The APK is debuggable.")
    if re.search(r"^testOnly=", badging, re.MULTILINE):
        raise ReleaseError("The APK is for tests only, which Android's installer refuses.")


def verify_signature(signature: str, cert_sha256: str) -> None:
    """[signature] is what `apksigner verify --verbose --print-certs` prints."""

    def values(pattern: str) -> list[str]:
        return re.findall(pattern, signature, re.MULTILINE)

    if signature.splitlines()[:1] != ["Verifies"]:
        raise ReleaseError("apksigner could not verify the APK.")
    if not values(r"^Verified using v(?:2|3|3\.1) scheme \([^)]*\): true$"):
        raise ReleaseError("The APK has no signature of scheme v2 or v3.")
    digests = values(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$")
    if values(r"^Number of signers: ([0-9]+)$") != ["1"] or len(digests) != 1:
        raise ReleaseError("The APK must have exactly one signer.")
    if values(r"^Signer #1 certificate DN: .*CN=Android Debug\b"):
        raise ReleaseError("The APK is signed with a debug key.")
    if digests[0] != normalize_sha256(cert_sha256):
        raise ReleaseError("The APK is not signed with the release key.")


def verify_optimized(apk: Path) -> None:
    """R8 leaves a marker in the code that says how it was run, and D8 one in code that was only converted."""
    with zipfile.ZipFile(apk) as archive:
        names = [name for name in archive.namelist() if re.fullmatch(r"classes[0-9]*\.dex", name)]
        if not names:
            raise ReleaseError("The APK has no code.")
        for name in names:
            markers = re.findall(rb"~~([A-Z0-9]+)(\{[^{}]*\})", archive.read(name))
            tools = [json.loads(options) for tool, options in markers if tool == b"R8"]
            modes = [(options.get("compilation-mode"), options.get("r8-mode")) for options in tools]
            if modes != [("release", "full")] or any(tool == b"D8" for tool, _ in markers):
                raise ReleaseError(f"R8 has not optimized the APK's {name}.")


def sha256_file(path: Path) -> str:
    with open(path, "rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def run_tool(*args: str | Path) -> str:
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout


def package_command(args: argparse.Namespace) -> None:
    """Checks the APK, and writes the three assets of the release to --out."""
    tag, version, code = f"v{args.version}", args.version, args.version_code
    parse_tag(tag)
    if not VERSION_CODE_BASE < code <= VERSION_CODE_BASE + MAX_RUN_NUMBER:
        raise ReleaseError(f"Version code {code} is not one of Audio's.")
    commit = required_env("GITHUB_SHA", SHA_PATTERN)
    cert = normalize_sha256(args.cert_sha256)
    built = find_apk(Path(args.apk_dir), version, code)
    tools = Path(args.build_tools)
    verify_badging(run_tool(tools / "aapt2", "dump", "badging", built), version, code)
    verify_signature(run_tool(tools / "apksigner", "verify", "--verbose", "--print-certs", built), cert)
    verify_optimized(built)

    out = Path(args.out)
    # A directory of its own: all that is in it gets published.
    out.mkdir(parents=True)
    name = f"swell-{version}.apk"
    shutil.copyfile(built, out / name)
    digest = sha256_file(out / name)
    (out / f"{name}.sha256").write_text(f"{digest}  {name}\n", encoding="utf-8")
    manifest = {
        "schemaVersion": MANIFEST_SCHEMA_VERSION,
        "tag": tag,
        "version": version,
        "channel": CHANNEL,
        "applicationId": APPLICATION_ID,
        "versionCode": code,
        "commit": commit,
        "signingCertSha256": cert,
        "apks": [{"abi": "universal", "name": name, "sha256": digest, "size": (out / name).stat().st_size}],
    }
    (out / MANIFEST_NAME).write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Checked {name}: {APPLICATION_ID} {version} ({code}), signed by {cert}.")


# --- Commands ------------------------------------------------------------------------------------


def main(argv: list[str]) -> None:
    parser = argparse.ArgumentParser(prog="release.py", description=__doc__.split("\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("next-tag").add_argument("bump", choices=("major", "minor", "patch"))
    commands.add_parser("changelog").add_argument("tag", nargs="?")
    commands.add_parser("metadata")
    commands.add_parser("require-newest")
    commands.add_parser("wait-for-ci")
    commands.add_parser("require-tag")
    commands.add_parser("keytool-sha256")
    package = commands.add_parser("package")
    package.add_argument("--version-code", required=True, type=int)
    for option in ("--version", "--apk-dir", "--out", "--build-tools", "--cert-sha256"):
        package.add_argument(option, required=True)
    args = parser.parse_args(argv)

    if args.command == "next-tag":
        write_outputs(tag=next_tag_for_head(Path.cwd(), args.bump))
    elif args.command == "changelog":
        sys.stdout.write(changelog(Path.cwd(), default_repository(Path.cwd()), args.tag))
    elif args.command == "metadata":
        tag = os.environ.get("GITHUB_REF_NAME", "")
        parse_tag(tag)
        write_outputs(version=tag[1:], version_code=version_code(os.environ.get("GITHUB_RUN_NUMBER")))
    elif args.command == "require-newest":
        require_newest_command()
    elif args.command == "wait-for-ci":
        wait_for_ci_command()
    elif args.command == "require-tag":
        require_tag_command()
    elif args.command == "keytool-sha256":
        print(parse_keytool_sha256(sys.stdin.read()))
    elif args.command == "package":
        package_command(args)


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except subprocess.CalledProcessError as error:
        sys.exit((error.stderr or "").strip() or f"{error.cmd[0]} failed ({error.returncode}).")
    except (ReleaseError, subprocess.SubprocessError, OSError, ValueError, KeyError) as error:
        sys.exit(f"{type(error).__name__}: {error}" if isinstance(error, KeyError) else str(error))
