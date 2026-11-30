#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: only hashes,
file paths and line numbers appear in its output.

Exit codes:
  0 - clean tree, no blocked hash found
  1 - at least one blocked hash found
  2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKED_HASHES = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces the guard must cover with the same implementation.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "logs",
    "context-bundles",
)

SKIP_DIR_NAMES = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}

# A token is any run of non-whitespace, non-quote characters.
TOKEN_RE = re.compile(r"[^\s\"'`]+|"[^"\n]*"|'[^'\n]*'")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


class GuardConfigError(Exception):
    """Raised when the blocked-hash configuration cannot be loaded."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load blocked hashes from a JSON file.

    Accepted shapes:
      - {"hashes": ["<hex>", ...]}
      - ["<hex>", ...]
    """
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except FileNotFoundError as exc:
        raise GuardConfigError(f"blocked hash file not found: {path}") from exc
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked hash file is not valid JSON: {path}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError("blocked hash file must be a list or an object with 'hashes'")

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash entries must be strings")
        normalized = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", normalized):
            raise GuardConfigError("blocked hash entries must be 64 hex characters")
        hashes.add(normalized)
    return hashes


def iter_files(roots: Sequence[str]) -> Iterator[str]:
    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        if not os.path.isdir(root):
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                yield os.path.join(dirpath, name)


def iter_tokens(path: str) -> Iterator[Tuple[int, str]]:
    """Yield (line_number, token) pairs; binary files are skipped."""
    try:
        with open(path, "r", encoding="utf-8", errors="strict") as handle:
            for lineno, line in enumerate(handle, start=1):
                for match in TOKEN_RE.finditer(line):
                    yield lineno, match.group(0)
    except (UnicodeDecodeError, OSError):
        return


def scan(roots: Sequence[str], blocked: Set[str]) -> Tuple[List[Match], int, int]:
    """Return (matches, files_scanned, hashes_compared)."""
    matches: List[Match] = []
    files_scanned = 0
    hashes_compared = 0
    for path in iter_files(roots):
        files_scanned += 1
        for lineno, token in iter_tokens(path):
            hashes_compared += 1
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(Match(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN]))
    return matches, files_scanned, hashes_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help="path to the blocked hash JSON file",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="path to scan; may be repeated (defaults to the standard surfaces)",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES

    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    matches, files_scanned, hashes_compared = scan(surfaces, blocked)

    for match in matches:
        print(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")

    if matches:
        print(
            f"entity_leak_guard: {len(matches)} blocked hash match(es) across "
            f"{files_scanned} file(s), {hashes_compared} hash(es) compared",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: clean - {files_scanned} file(s) scanned, "
        f"{hashes_compared} hash(es) compared against {len(blocked)} blocked hash(es)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
