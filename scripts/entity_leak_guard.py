#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

Exit codes:
  0 - clean tree, no blocked hash matched
  1 - at least one blocked hash matched
  2 - configuration / usage error

Report format (stdout):
  LEAK <path>:<line> sha256:<hash-prefix>
  SUMMARY files=<n> hashes=<m> matches=<k>

Only file paths, line numbers and hash prefixes are ever emitted. Plaintext
blocked names are never read into this process: the blocklist file contains
SHA-256 digests only.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

DEFAULT_BLOCKLIST = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    ".github",
)
SKIP_DIRS = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
    ".eneik",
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
MAX_BYTES = 2 * 1024 * 1024


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load the blocklist. Accepts a JSON list of hex digests or an object
    with a 'hashes' list. Values are normalised to lowercase hex."""
    if not path.is_file():
        raise SystemExit(f"entity_leak_guard: blocklist not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise SystemExit(f"entity_leak_guard: cannot parse blocklist {path}: {exc}")

    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise SystemExit("entity_leak_guard: blocklist must be a list or object")

    hashes: Set[str] = set()
    for entry in entries:
        if isinstance(entry, str):
            value = entry
        elif isinstance(entry, dict):
            value = entry.get("sha256") or entry.get("hash") or ""
        else:
            continue
        value = value.strip().lower()
        if len(value) == 64 and all(c in "0123456789abcdef" for c in value):
            hashes.add(value)
    return hashes


def iter_files(targets: Sequence[str]) -> Iterator[Path]:
    for target in targets:
        root = Path(target)
        if not root.exists():
            continue
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def scan_file(path: Path, blocked: Set[str]) -> List[Tuple[int, str]]:
    """Return (line_number, hash_prefix) for every blocked hash found."""
    try:
        if path.stat().st_size > MAX_BYTES:
            return []
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return []

    findings: List[Tuple[int, str]] = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                findings.append((lineno, digest[:HASH_PREFIX_LEN]))
    return findings


def run(targets: Sequence[str], blocklist: Path) -> int:
    blocked = load_blocked_hashes(blocklist)
    if not blocked:
        print("entity_leak_guard: blocklist is empty", file=sys.stderr)
        return 2

    files_scanned = 0
    matches = 0
    for path in iter_files(targets):
        files_scanned += 1
        for lineno, prefix in scan_file(path, blocked):
            matches += 1
            print(f"LEAK {path}:{lineno} sha256:{prefix}")

    print(
        f"SUMMARY files={files_scanned} hashes={len(blocked)} matches={matches}"
    )
    return 1 if matches else 0


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "--blocklist",
        default=str(DEFAULT_BLOCKLIST),
        help="path to JSON blocklist of SHA-256 digests",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        default=list(DEFAULT_TARGETS),
        help="files or directories to scan",
    )
    args = parser.parse_args(list(argv) if argv is not None else None)
    return run(args.targets, Path(args.blocklist))


if __name__ == "__main__":
    sys.exit(main())
