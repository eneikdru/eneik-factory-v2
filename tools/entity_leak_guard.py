#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact (source code, prompts, logs, context bundles). The guard never
holds or prints a plaintext blocked name: the blocklist is hashed at load
time and only hash prefixes appear in the report.

Exit codes:
  0 - clean tree, no blocked hash matched
  1 - at least one blocked hash matched (leak detected)
  2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, Sequence

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKLIST = Path(__file__).resolve().parent / "entity_leak_blocklist.json"
DEFAULT_TARGETS = (".",)
SKIP_DIR_NAMES = {
    ".git",
    ".hg",
    ".svn",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
    ".idea",
    ".gradle",
}
BINARY_SNIFF_BYTES = 8192


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


@dataclass(frozen=True)
class ScanStats:
    files_scanned: int
    hashes_compared: int


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(blocklist_path: Path) -> set[str]:
    """Load blocked names and return their SHA-256 hex digests.

    The plaintext names are discarded immediately after hashing; only the
    digest set is retained for the rest of the process lifetime.
    """
    try:
        raw = blocklist_path.read_text(encoding="utf-8")
    except OSError as exc:
        raise SystemExit(f"entity_leak_guard: cannot read blocklist: {exc}")
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise SystemExit(f"entity_leak_guard: blocklist is not valid JSON: {exc}")

    names: list[str] = []
    if isinstance(payload, dict):
        entries = payload.get("blocked_names", [])
    elif isinstance(payload, list):
        entries = payload
    else:
        raise SystemExit("entity_leak_guard: blocklist must be a list or an object with 'blocked_names'")

    for entry in entries:
        if isinstance(entry, str) and entry.strip():
            names.append(entry.strip())
        elif isinstance(entry, dict) and isinstance(entry.get("name"), str) and entry["name"].strip():
            names.append(entry["name"].strip())

    return {sha256_hex(name) for name in names}


def iter_candidate_files(targets: Sequence[str], repo_root: Path) -> Iterator[Path]:
    for target in targets:
        base = (repo_root / target).resolve() if not os.path.isabs(target) else Path(target)
        if base.is_file():
            yield base
            continue
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
            for filename in sorted(filenames):
                yield Path(dirpath) / filename


def is_probably_binary(path: Path) -> bool:
    try:
        with path.open("rb") as handle:
            chunk = handle.read(BINARY_SNIFF_BYTES)
    except OSError:
        return True
    return b"\x00" in chunk


def scan_file(path: Path, blocked_hashes: set[str], repo_root: Path) -> tuple[list[Match], int]:
    """Scan one file. Returns matches and the number of hash comparisons made."""
    if is_probably_binary(path):
        return [], 0
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return [], 0

    try:
        display_path = str(path.resolve().relative_to(repo_root))
    except ValueError:
        display_path = str(path)

    matches: list[Match] = []
    comparisons = 0
    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in line.split():
            stripped = token.strip("\"'`,;:()[]{}")
            if not stripped:
                continue
            comparisons += 1
            digest = sha256_hex(stripped)
            if digest in blocked_hashes:
                matches.append(Match(path=display_path, line=line_no, hash_prefix=digest[:HASH_PREFIX_LEN]))
    return matches, comparisons


def scan(targets: Sequence[str], blocked_hashes: set[str], repo_root: Path) -> tuple[list[Match], ScanStats]:
    all_matches: list[Match] = []
    files_scanned = 0
    hashes_compared = 0
    for path in iter_candidate_files(targets, repo_root):
        matches, comparisons = scan_file(path, blocked_hashes, repo_root)
        files_scanned += 1
        hashes_compared += comparisons
        all_matches.extend(matches)
    return all_matches, ScanStats(files_scanned=files_scanned, hashes_compared=hashes_compared)


def format_report(matches: Iterable[Match], stats: ScanStats) -> str:
    lines: list[str] = []
    for match in matches:
        lines.append(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")
    lines.append(
        f"entity_leak_guard: compared {stats.hashes_compared} hashes across {stats.files_scanned} files"
    )
    if matches:
        lines.append(f"entity_leak_guard: {len(list(matches))} blocked hash match(es) detected")
    else:
        lines.append("entity_leak_guard: clean")
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument("--blocklist", default=str(DEFAULT_BLOCKLIST), help="path to the blocked-name blocklist")
    parser.add_argument("--repo-root", default=os.getcwd(), help="repository root used for relative paths")
    parser.add_argument("targets", nargs="*", default=list(DEFAULT_TARGETS), help="files or directories to scan")
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    blocked_hashes = load_blocked_hashes(Path(args.blocklist))
    if not blocked_hashes:
        print("entity_leak_guard: blocklist is empty, nothing to compare", file=sys.stderr)
        return 2

    matches, stats = scan(args.targets, blocked_hashes, repo_root)
    print(format_report(matches, stats))
    return 1 if matches else 0


if __name__ == "__main__":
    raise SystemExit(main())
