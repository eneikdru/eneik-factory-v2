#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocklist is a
list of hex digests, and matches are reported as path, line number and a short
hash prefix only.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found
    2 - usage / configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_BLOCKED_HASHES = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces covered by the single implementation: code, prompts, logs, context bundles.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend",
    "prompts",
    "logs",
    "context",
    "contexts",
    ".github",
)

DEFAULT_EXCLUDED_DIRS = frozenset(
    {
        ".git",
        ".eneik",
        "node_modules",
        "target",
        "build",
        "dist",
        ".venv",
        "venv",
        "__pycache__",
    }
)

# Candidate token boundaries: split on anything that is not a word char, dash or dot.
TOKEN_SPLIT = re.compile(r"[^0-9A-Za-z_.\-]+")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> List[str]:
    """Load blocked hashes from a JSON file.

    Accepted shapes:
        ["<hex>", ...]
        {"hashes": ["<hex>", ...]}
        {"blocked_hashes": ["<hex>", ...]}
    """
    with open(path, "r", encoding="utf-8") as handle:
        data = json.load(handle)

    if isinstance(data, list):
        raw = data
    elif isinstance(data, dict):
        raw = data.get("hashes") or data.get("blocked_hashes") or []
    else:
        raise ValueError("blocked hashes file must be a list or an object with a 'hashes' key")

    hashes: List[str] = []
    for entry in raw:
        if isinstance(entry, str):
            value = entry
        elif isinstance(entry, dict) and isinstance(entry.get("sha256"), str):
            value = entry["sha256"]
        else:
            raise ValueError("each blocked hash entry must be a hex string or an object with 'sha256'")
        value = value.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", value):
            raise ValueError("blocked hash entries must be 64-character hex SHA-256 digests")
        hashes.append(value)
    return hashes


def iter_files(roots: Sequence[str], excluded_dirs: Iterable[str]) -> Iterator[str]:
    excluded = set(excluded_dirs)
    for root in roots:
        if not os.path.exists(root):
            continue
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in excluded)
            for name in sorted(filenames):
                yield os.path.join(dirpath, name)


def scan_file(path: str, blocked: Sequence[str]) -> Iterator[Match]:
    blocked_set = set(blocked)
    try:
        with open(path, "r", encoding="utf-8", errors="ignore") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in TOKEN_SPLIT.split(line):
                    if not token:
                        continue
                    digest = sha256_hex(token)
                    if digest in blocked_set:
                        yield Match(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
    except (OSError, UnicodeError):
        return


def run(roots: Sequence[str], blocked_path: str, excluded_dirs: Iterable[str]) -> int:
    blocked = load_blocked_hashes(blocked_path)
    files_scanned = 0
    matches: List[Match] = []

    for path in iter_files(roots, excluded_dirs):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))

    if matches:
        for match in matches:
            print(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")
        print(
            f"entity_leak_guard: {len(matches)} blocked hash match(es) across "
            f"{files_scanned} file(s); {len(blocked)} hash(es) compared"
        )
        return 1

    print(
        f"entity_leak_guard: clean; {files_scanned} file(s) scanned, "
        f"{len(blocked)} hash(es) compared"
    )
    return 0


def parse_args(argv: Sequence[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "roots",
        nargs="*",
        default=list(DEFAULT_SURFACES),
        help="Files or directories to scan (default: standard surfaces)",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help="Path to the JSON file of blocked SHA-256 hashes",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        default=[],
        help="Additional directory name to skip",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    excluded = set(DEFAULT_EXCLUDED_DIRS) | set(args.exclude_dir)
    try:
        return run(args.roots, args.blocked_hashes, excluded)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
