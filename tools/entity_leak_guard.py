#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository artifacts for plaintext occurrences of blocked entity names
without ever storing those names in plaintext. The blocklist holds only
salted SHA-256 digests; matching is done by tokenising candidate words from
scanned files, hashing each candidate with the same salt, and comparing the
digest against the blocklist.

Exit codes:
  0 - clean scan, summary printed
  1 - leak detected (file and line reported)
  2 - configuration or target error (fails loudly, never silently passes)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from pathlib import Path
from typing import Iterable, Iterator, List, Tuple

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_BLOCKLIST = Path(__file__).resolve().parent / "entity_leak_blocklist.json"

# Candidate token pattern: word-ish runs including digits, hyphens and underscores.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

# Directories and file suffixes that are never scanned.
SKIP_DIR_NAMES = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
}
SKIP_SUFFIXES = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".jar",
    ".class",
    ".woff",
    ".woff2",
    ".ttf",
}


def digest(salt: str, candidate: str) -> str:
    """Return the salted SHA-256 hex digest of a candidate token."""
    return hashlib.sha256((salt + candidate).encode("utf-8")).hexdigest()


def load_salt(explicit: str | None) -> str:
    """Resolve the salt from CLI, environment, or fail loudly."""
    salt = explicit or os.environ.get(DEFAULT_SALT_ENV)
    if not salt:
        raise SystemExit(
            "entity_leak_guard: missing salt; set %s or pass --salt" % DEFAULT_SALT_ENV
        )
    return salt


def load_blocklist(path: Path) -> set[str]:
    """Load the set of salted digests from the blocklist JSON file."""
    if not path.is_file():
        raise SystemExit("entity_leak_guard: blocklist not found: %s" % path)
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise SystemExit("entity_leak_guard: cannot read blocklist %s: %s" % (path, exc))
    digests = data.get("digests") if isinstance(data, dict) else None
    if not isinstance(digests, list) or not all(isinstance(d, str) for d in digests):
        raise SystemExit("entity_leak_guard: blocklist must contain a 'digests' string list")
    return {d.lower() for d in digests}


def iter_files(targets: Iterable[Path]) -> Iterator[Path]:
    """Yield scannable files under the given targets."""
    for target in targets:
        if not target.exists():
            raise SystemExit("entity_leak_guard: scan target does not exist: %s" % target)
        if target.is_file():
            yield target
            continue
        for root, dirs, files in os.walk(target):
            dirs[:] = [d for d in dirs if d not in SKIP_DIR_NAMES]
            for name in files:
                candidate = Path(root) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def scan_file(path: Path, salt: str, blocked: set[str]) -> List[Tuple[int, str]]:
    """Return (line_number, digest) hits for a single file."""
    hits: List[Tuple[int, str]] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError as exc:
        raise SystemExit("entity_leak_guard: cannot read %s: %s" % (path, exc))
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            if digest(salt, token) in blocked:
                hits.append((lineno, digest(salt, token)))
    return hits


def main(argv: List[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("targets", nargs="+", help="Files or directories to scan")
    parser.add_argument("--salt", default=None, help="Salt for digesting candidates")
    parser.add_argument(
        "--blocklist",
        default=str(DEFAULT_BLOCKLIST),
        help="Path to the salted digest blocklist JSON",
    )
    args = parser.parse_args(argv)

    salt = load_salt(args.salt)
    blocked = load_blocklist(Path(args.blocklist))
    targets = [Path(t) for t in args.targets]

    scanned = 0
    leaks = 0
    for path in iter_files(targets):
        scanned += 1
        for lineno, hit in scan_file(path, salt, blocked):
            leaks += 1
            print("LEAK %s:%d digest=%s" % (path, lineno, hit[:12]))

    if leaks:
        print("entity_leak_guard: %d leak(s) across %d scanned artifact(s)" % (leaks, scanned))
        return 1

    print("entity_leak_guard: clean; scanned %d artifact(s)" % scanned)
    return 0


if __name__ == "__main__":
    sys.exit(main())
