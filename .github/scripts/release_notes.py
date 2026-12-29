"""Build notes from published tags on this branch, including direct pushes as well as PRs."""

import re
import subprocess
import sys
from pathlib import Path


def git(*args):
    return subprocess.check_output(["git", *args], encoding="utf-8").splitlines()


def previous_tag(tag, published):
    # A tag from an abandoned build or another release branch is not a baseline.
    for candidate in git("tag", "--merged", tag, "--sort=-version:refname"):
        if (candidate in published and re.fullmatch(r"v\d+\.\d+\.\d+", candidate)
                and version(candidate) < version(tag)):
            return candidate
    return None


def version(tag):
    return tuple(map(int, tag[1:].split(".")))


def main(tag, repository):
    props = dict(re.findall(r"^(modVersion|bridgeVersion)\s*=\s*(\S+)",
                            Path("gradle.properties").read_text(encoding="utf-8"), re.M))
    if not re.fullmatch(r"v\d+\.\d+\.\d+", tag) or tag != "v" + props["modVersion"]:
        sys.exit("Use vX.Y.Z matching modVersion in gradle.properties")
    if git("rev-parse", f"refs/tags/{tag}^{{commit}}") != git("rev-parse", "HEAD"):
        sys.exit("Tag does not point to the tested commit")

    client = f"gtnhqol-{props['modVersion']}.jar"
    bridge = f"gtnhqol-bridge-{props['bridgeVersion']}.jar"
    if {p.name for p in Path("dist").glob("*.jar") if p.is_file()} != {client, bridge}:
        sys.exit(f"Expected just {client} and {bridge}")

    previous = previous_tag(tag, set(sys.stdin.read().splitlines()))
    base = f"https://github.com/{repository}"
    print("**GT New Horizons 2.9.3** · Minecraft 1.7.10 · Forge\n")
    print(f"- [Client]({base}/releases/download/{tag}/{client}) — install in your game's `mods` folder.")
    print(f"- [Optional server bridge]({base}/releases/download/{tag}/{bridge}) — for ServerUtilities claims and team inventories.")
    print(f"\n[English guide]({base}/blob/{tag}/README.md) · [Инструкция на русском]({base}/blob/{tag}/README.ru.md)")

    if previous:
        print(f"\n## Changes since {previous}\n")
        print(f"[Compare {previous} → {tag}]({base}/compare/{previous}...{tag})\n")
    else:
        print(f"\n## First release\n\n[Full history]({base}/commits/{tag}/)\n")

    revision = f"{previous}..{tag}" if previous else tag
    commits = git("log", "--format=%H%x09%s", revision, "--")
    print(f"### Commits ({len(commits)})\n")
    # Leave room for the header and links in the release description.
    remaining = 100_000
    for line in commits:
        sha, subject = line.split("\t", 1)
        subject = re.sub(r"([\\`*_[\]<>])", r"\\\1", subject).replace("@", "@\u200b")
        entry = f"- [`{sha[:7]}`]({base}/commit/{sha}) {subject}"
        remaining -= len(entry.encode("utf-8")) + 1
        if remaining < 0:
            print("\nSee the history link above for the remaining commits.")
            break
        print(entry)


if __name__ == "__main__":
    main(*sys.argv[1:])
