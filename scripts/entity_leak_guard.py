#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: it loads only the
digests from the blocked-hash registry and reports only a file path, a line
number and a short hash prefix for each match.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (hard blocking gate)
    2 - configuration or usage error (fail closed)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Matching is by suffix so nested trees are covered too.
DEFAULT_INCLUDE_SUFFIXES: Tuple[str, ...] = (
    ".java",
    ".kt",
    ".py",
    ".js",
    ".ts",
    ".svelte",
    ".json",
    ".yaml",
    ".yml",
    ".md",
    ".txt",
    ".log",
    ".properties",
    ".sql",
    ".xml",
    ".html",
    ".css",
)

DEFAULT_EXCLUDE_DIRS: Tuple[str, ...] = (
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
)

# A token is a maximal run of word characters, dots, dashes and slashes.
# Blocked names are matched as whole tokens so that a substring of an
# unrelated identifier does not produce a false positive.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-/]+")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


class GuardConfigError(Exception):
    """Raised when the blocked-hash registry cannot be trusted."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> Set[str]:
    """Load the set of blocked SHA-256 digests.

    The registry stores digests only. Any entry that is not a 64-character
    lowercase hex string is rejected so a plaintext name can never be
    smuggled into the guard through its own configuration.
    """
    if not registry_path.is_file():
        raise GuardConfigError(
            "blocked-hash registry not found: {0}".format(registry_path)
        )
    try:
        raw = json.loads(registry_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise GuardConfigError(
            "blocked-hash registry is unreadable: {0}".format(exc)
        ) from exc

    if isinstance(raw, dict):
        entries = raw.get("hashes", raw.get("blocked_hashes", []))
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError("blocked-hash registry has an unsupported shape")

    hashes: Set[str] = set()
    for entry in entries:
        if isinstance(entry, dict):
            entry = entry.get("sha256", entry.get("hash"))
        if not isinstance(entry, str):
            raise GuardConfigError("blocked-hash registry contains a non-string entry")
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError(
                "blocked-hash registry contains a non-digest entry; "
                "plaintext names are not permitted in the registry"
            )
        hashes.add(digest)
    return hashes


def iter_files(
    roots: Sequence[Path],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[Path]:
    excluded = set(exclude_dirs)
    suffixes = tuple(s.lower() for s in include_suffixes)
    for root in roots:
        if root.is_file():
            yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in excluded)
            for name in sorted(filenames):
                if name.lower().endswith(suffixes):
                    yield Path(dirpath) / name


def scan_file(path: Path, blocked: Set[str]) -> List[Match]:
    """Return matches for one file. Never returns or logs plaintext names."""
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=line_no,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return matches


def scan(
    roots: Sequence[Path],
    blocked: Set[str],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Tuple[List[Match], int]:
    matches: List[Match] = []
    files_scanned = 0
    for path in iter_files(roots, include_suffixes, exclude_dirs):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (reports hashes only)."
    )
    parser.add_argument(
        "paths",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_REGISTRY),
        help="Path to the blocked-hash registry (digests only).",
    )
    parser.add_argument(
        "--include-suffix",
        action="append",
        dest="include_suffixes",
        default=None,
        help="Restrict scanning to this suffix (repeatable).",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        dest="exclude_dirs",
        default=None,
        help="Skip this directory name (repeatable).",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    registry_path = Path(args.registry)
    roots = [Path(p) for p in args.paths]
    include_suffixes = tuple(args.include_suffixes or DEFAULT_INCLUDE_SUFFIXES)
    exclude_dirs = tuple(args.exclude_dirs or DEFAULT_EXCLUDE_DIRS)

    try:
        blocked = load_blocked_hashes(registry_path)
    except GuardConfigError as exc:
        print("entity_leak_guard: configuration error: {0}".format(exc), file=sys.stderr)
        return 2

    matches, files_scanned = scan(roots, blocked, include_suffixes, exclude_dirs)

    if matches:
        for match in matches:
            print(
                "LEAK {path}:{line} sha256:{prefix}".format(
                    path=match.path,
                    line=match.line,
                    prefix=match.hash_prefix,
                )
            )
        print(
            "entity_leak_guard: {matches} match(es) across {files} file(s); "
            "{hashes} blocked hash(es) compared".format(
                matches=len(matches),
                files=files_scanned,
                hashes=len(blocked),
            ),
            file=sys.stderr,
        )
        return 1

    print(
        "entity_leak_guard: clean; {files} file(s) scanned, "
        "{hashes} blocked hash(es) compared".format(
            files=files_scanned, hashes=len(blocked)
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
