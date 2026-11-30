#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the only inputs it
reads are pre-computed hashes, and the only outputs it emits are file paths,
line numbers and hash prefixes.

Exit codes:
  0 - clean tree, no blocked hash matched
  1 - at least one blocked hash matched (blocking gate)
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
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_HASH_FILE = "docs/factory-2.0/blocked_hashes.json"
DEFAULT_HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation: code, prompts, logs, context bundles.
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
    ".xml",
    ".sql",
    ".html",
    ".css",
    ".sh",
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
    ".idea",
    ".gradle",
)

# Token boundaries: a blocked name is matched as a whole token, not as a
# substring of a longer identifier. This keeps the hash comparison faithful to
# the original name without ever reconstructing the name itself.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


def load_blocked_hashes(hash_file: Path) -> Set[str]:
    """Load the set of blocked SHA-256 hex digests.

    Accepts either a JSON list of hex strings or an object with a
    ``blocked_hashes`` list. Values are normalised to lowercase hex.
    """
    if not hash_file.is_file():
        raise GuardConfigError(f"blocked hash file not found: {hash_file}")
    try:
        raw = json.loads(hash_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {hash_file}: {exc}") from exc

    if isinstance(raw, dict):
        values = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        values = raw
    else:
        raise GuardConfigError("blocked hash file must be a JSON list or object with 'blocked_hashes'")

    hashes: Set[str] = set()
    for value in values:
        if not isinstance(value, str):
            raise GuardConfigError("blocked hash entries must be strings")
        digest = value.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise GuardConfigError("blocked hash entries must be 64-char hex SHA-256 digests")
        hashes.add(digest)
    return hashes


def iter_files(root: Path, include_suffixes: Sequence[str], exclude_dirs: Sequence[str]) -> Iterator[Path]:
    """Yield candidate files under ``root`` honouring include/exclude rules."""
    excluded = set(exclude_dirs)
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in excluded)
        for name in sorted(filenames):
            path = Path(dirpath) / name
            if include_suffixes and path.suffix.lower() not in include_suffixes:
                continue
            yield path


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def scan_file(path: Path, blocked: Set[str], prefix_len: int) -> List[Match]:
    """Scan a single file for tokens whose SHA-256 is in ``blocked``."""
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(Match(path=str(path), line=lineno, hash_prefix=digest[:prefix_len]))
    return matches


def scan_tree(
    root: Path,
    blocked: Set[str],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
    prefix_len: int,
) -> Tuple[List[Match], int]:
    """Scan the whole tree. Returns (matches, files_compared)."""
    matches: List[Match] = []
    files_compared = 0
    for path in iter_files(root, include_suffixes, exclude_dirs):
        files_compared += 1
        matches.extend(scan_file(path, blocked, prefix_len))
    return matches, files_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports only paths, line numbers and hash prefixes.",
    )
    parser.add_argument("--root", default=".", help="root directory to scan (default: .)")
    parser.add_argument("--hash-file", default=DEFAULT_HASH_FILE, help="JSON file of blocked SHA-256 digests")
    parser.add_argument("--prefix-len", type=int, default=DEFAULT_HASH_PREFIX_LEN, help="hash prefix length to report")
    parser.add_argument("--include-suffix", action="append", default=None, help="file suffix to include (repeatable)")
    parser.add_argument("--exclude-dir", action="append", default=None, help="directory name to exclude (repeatable)")
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    root = Path(args.root).resolve()
    hash_file = Path(args.hash_file)
    if not hash_file.is_absolute():
        hash_file = root / hash_file

    include_suffixes = tuple(args.include_suffix) if args.include_suffix else DEFAULT_INCLUDE_SUFFIXES
    exclude_dirs = tuple(args.exclude_dir) if args.exclude_dir else DEFAULT_EXCLUDE_DIRS

    try:
        blocked = load_blocked_hashes(hash_file)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    matches, files_compared = scan_tree(root, blocked, include_suffixes, exclude_dirs, args.prefix_len)

    for match in matches:
        print(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")

    print(
        f"entity_leak_guard: compared {len(blocked)} blocked hashes against {files_compared} files; "
        f"{len(matches)} match(es)"
    )
    return 1 if matches else 0


if __name__ == "__main__":
    sys.exit(main())
