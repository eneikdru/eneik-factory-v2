#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 digests of blocked entity names against every scanned
artefact surface (code, prompts, logs, context bundles). The guard never
holds or prints a plaintext blocked name: it loads only pre-computed
hashes from docs/factory-2.0/blocked_hashes.json and reports matches as
(file path, line number, hash prefix).

Exit codes:
  0 - clean tree, no blocked hash found
  1 - at least one blocked hash found (blocking)
  2 - guard misconfiguration (missing/invalid hash file, bad surface)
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
from typing import Iterable, Iterator, Sequence

HASH_PREFIX_LEN = 12
DEFAULT_HASH_FILE = "docs/factory-2.0/blocked_hashes.json"

# Single source of truth for every surface the guard covers. Adding a new
# surface means adding a root here, never writing a second scanner.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "logs",
    "context-bundles",
)

SKIP_DIR_NAMES = frozenset(
    {
        ".git",
        ".eneik",
        "node_modules",
        "target",
        "build",
        "dist",
        ".venv",
        "__pycache__",
    }
)

# A token is any run of word characters, hyphens, dots or slashes. We hash
# candidate tokens and also whole trimmed lines, so a blocked name embedded
# in prose or a log line is still caught without ever being printed.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-/]{2,}")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@dataclass(frozen=True)
class Match:
    path: str
    line_number: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: sha256:{self.hash_prefix}"


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


def load_blocked_hashes(hash_file: Path) -> frozenset[str]:
    """Load pre-computed SHA-256 digests. Never accepts plaintext names."""
    if not hash_file.is_file():
        raise GuardConfigError(f"blocked hash file not found: {hash_file}")
    try:
        raw = json.loads(hash_file.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked hash file is not valid JSON: {exc}") from exc

    entries: Iterable[object]
    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError("blocked hash file must be a list or an object with 'hashes'")

    hashes: set[str] = set()
    for entry in entries:
        if isinstance(entry, str):
            candidate = entry
        elif isinstance(entry, dict) and isinstance(entry.get("sha256"), str):
            candidate = entry["sha256"]
        else:
            raise GuardConfigError("each blocked hash entry must be a hex string or {'sha256': ...}")
        candidate = candidate.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", candidate):
            raise GuardConfigError("blocked hash entries must be 64-character hex SHA-256 digests")
        hashes.add(candidate)

    if not hashes:
        raise GuardConfigError("blocked hash file contains no hashes")
    return frozenset(hashes)


def iter_files(roots: Sequence[Path]) -> Iterator[Path]:
    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
            for name in sorted(filenames):
                yield Path(dirpath) / name


def candidate_tokens(line: str) -> Iterator[str]:
    stripped = line.strip()
    if stripped:
        yield stripped
    for token in TOKEN_RE.findall(line):
        yield token


def scan_file(path: Path, blocked: frozenset[str]) -> Iterator[Match]:
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in candidate_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(str(path), line_number, digest[:HASH_PREFIX_LEN])
                break


def scan(roots: Sequence[Path], blocked: frozenset[str]) -> tuple[list[Match], int]:
    matches: list[Match] = []
    files_scanned = 0
    for path in iter_files(roots):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument(
        "--hash-file",
        default=DEFAULT_HASH_FILE,
        help=f"path to blocked SHA-256 hashes (default: {DEFAULT_HASH_FILE})",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="root to scan; repeatable. Defaults to the built-in surface list.",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        blocked = load_blocked_hashes(Path(args.hash_file))
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    roots = [Path(s) for s in (args.surfaces or DEFAULT_SURFACES)]
    matches, files_scanned = scan(roots, blocked)

    for match in matches:
        print(match.render())

    print(
        f"entity_leak_guard: compared {len(blocked)} hashes against "
        f"{files_scanned} files across {len(roots)} surfaces; "
        f"{len(matches)} match(es)"
    )
    return 1 if matches else 0


if __name__ == "__main__":
    sys.exit(main())
