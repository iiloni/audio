#!/usr/bin/env bash
# Creates, lists and removes Git worktrees of Audio. See WORKTREES.md.
set -euo pipefail

caller=$PWD
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$repo_root"

# A path as whoever called this meant it.
absolute() {
    [[ $1 == /* ]] && printf '%s' "$1" || printf '%s' "$caller/$1"
}

slugify() {
    printf '%s' "$1" | tr '[:upper:]' '[:lower:]' | sed -E 's#[^a-z0-9]+#-#g; s#^-+##; s#-+$##'
}

primary_worktree() {
    git worktree list --porcelain | sed -n 's/^worktree //p' | head -n 1
}

confirm() {
    local answer
    read -r -p "$1 [y/N] " answer
    [[ "$answer" == "y" || "$answer" == "Y" ]]
}

create_worktree() {
    local branch=$1 target name
    git check-ref-format --branch "$branch" >/dev/null
    # A primary checkout named like `audio-main` yields siblings like `audio-<branch>`.
    name="$(basename "$(primary_worktree)")"
    name="${name%-main}-$(slugify "$branch")"
    if [[ -n ${2:-} ]]; then
        target=$(absolute "$2")
    else
        target="$(dirname "$(primary_worktree)")/$name"
    fi

    if [[ -n "$(git status --porcelain)" ]]; then
        echo "Note: uncommitted changes in $repo_root are not copied into the new worktree."
    fi
    if git show-ref --verify --quiet "refs/heads/$branch"; then
        git worktree add "$target" "$branch"
    elif git show-ref --verify --quiet "refs/remotes/origin/$branch"; then
        # Someone's pull request, as last fetched.
        git worktree add --track -b "$branch" "$target" "origin/$branch"
    else
        git worktree add -b "$branch" "$target" HEAD
    fi
    echo "Worktree ready at $(cd "$target" && pwd)"
}

resolve_worktree() {
    local query=$1 directory
    directory=$(absolute "$query")
    [[ ! -d "$directory" ]] || directory=$(cd "$directory" && pwd -P)
    git worktree list --porcelain | awk -v query="$query" -v directory="$directory" '
        /^worktree / { path = substr($0, 10); branch = "" }
        /^branch / { branch = substr($0, 8); sub(/^refs\/heads\//, "", branch) }
        /^$/ {
            if (path == directory || branch == query) { print path "\t" branch; found = 1; exit }
        }
        END {
            if (!found && (path == directory || branch == query)) print path "\t" branch
        }
    ' | head -n 1
}

# Ignored paths that are safe to discard with a worktree: Gradle, Kotlin and native build
# output and caches. Local configuration and signing material (local.properties, .idea/,
# *.jks, *.keystore, keystore.properties) stay protected.
DISPOSABLE='(^|/)(build|\.gradle|\.kotlin|\.cxx|\.externalNativeBuild|captures|__pycache__)(/|$)|\.log$'

remove_worktree() {
    local query=$1
    shift
    local delete_branch=false assume_yes=false allow_artifacts=true option
    local match target branch status ignored filter
    for option in "$@"; do
        case "$option" in
            --delete-branch) delete_branch=true ;;
            -y | --yes) assume_yes=true ;;
            --strict) allow_artifacts=false ;;
            *)
                echo "Unknown remove option: $option" >&2
                exit 2
                ;;
        esac
    done
    match=$(resolve_worktree "$query")
    [[ -n "$match" ]] || {
        echo "No worktree found for '$query'." >&2
        exit 1
    }
    IFS=$'\t' read -r target branch <<<"$match"
    [[ "$target" != "$(primary_worktree)" ]] || {
        echo "Refusing to remove the primary worktree." >&2
        exit 1
    }
    [[ "$target" != "$repo_root" ]] || {
        echo "Run removal from another worktree, or use self-remove." >&2
        exit 1
    }

    status=$(git -C "$target" status --porcelain --untracked-files=all)
    [[ -z "$status" ]] || {
        echo "Refusing to remove a dirty worktree:" >&2
        printf '%s\n' "$status" >&2
        exit 1
    }

    # A branch keeps its commits. Without one, nothing would know of those made here.
    if [[ -z "$branch" && -z "$(git -C "$target" for-each-ref --contains HEAD --count 1)" ]]; then
        echo "Refusing to remove a worktree whose commits are on no branch: $(git -C "$target" log -1 --format='%h %s')" >&2
        echo "Create a branch there, then retry." >&2
        exit 1
    fi

    filter='^$'
    $allow_artifacts && filter="$DISPOSABLE"
    ignored=$(
        git -C "$target" -c core.quotePath=false status --porcelain --ignored --untracked-files=all -z |
            tr '\0' '\n' |
            sed -n 's/^!! //p' |
            grep -E -v "$filter" || true
    )
    if [[ -n "$ignored" ]]; then
        echo "Refusing to remove a worktree containing unexpected ignored files:" >&2
        printf '%s\n' "$ignored" >&2
        echo "Move or remove those files explicitly, then retry." >&2
        exit 1
    fi

    if ! $assume_yes && ! confirm "Remove worktree $target${branch:+ ($branch)}?"; then
        echo "Cancelled."
        exit 1
    fi
    git worktree remove --force "$target"
    echo "Removed worktree: $target"
    if $delete_branch && [[ -n "$branch" ]]; then
        # Git does not see that a squash-merged branch is merged. The worktree is gone by now either way.
        git branch -d "$branch" || echo "Branch preserved: $branch"
    elif [[ -n "$branch" ]]; then
        echo "Branch preserved: $branch"
    fi
}

self_remove_worktree() {
    local primary
    primary=$(primary_worktree)
    [[ "$repo_root" != "$primary" ]] || {
        echo "Refusing to self-remove the primary worktree." >&2
        exit 1
    }
    [[ -x "$primary/scripts/worktree.sh" ]] || {
        echo "The primary worktree has no executable cleanup script; update its main first." >&2
        exit 1
    }
    cd "$primary"
    exec "$primary/scripts/worktree.sh" remove "$repo_root" "$@"
}

list_worktrees() {
    git worktree list
}

usage() {
    cat <<'USAGE'
Usage:
  ./scripts/worktree.sh create <branch> [target-directory]
  ./scripts/worktree.sh list
  ./scripts/worktree.sh remove <branch-or-path> [--delete-branch] [-y|--yes] [--strict]
  ./scripts/worktree.sh self-remove [--delete-branch] [-y|--yes] [--strict]
USAGE
}

case "${1:-}" in
    create)
        [[ $# -ge 2 ]] || {
            usage >&2
            exit 1
        }
        create_worktree "$2" "${3:-}"
        ;;
    list) list_worktrees ;;
    remove)
        [[ $# -ge 2 ]] || {
            usage >&2
            exit 1
        }
        shift
        remove_worktree "$@"
        ;;
    self-remove)
        shift
        self_remove_worktree "$@"
        ;;
    *)
        usage >&2
        exit 1
        ;;
esac
