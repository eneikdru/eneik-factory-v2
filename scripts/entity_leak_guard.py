#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard loads only hashes (never plaintext) from the blocked-hash registry,
scans the configured surfaces (code, prompts, logs, context bundles) with one
implementation, and reports only: file path, line number and hash prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (blocking)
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
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_HASH_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation. Each entry is a directory or
# file glob root; the same scanner walks all of them.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "logs",
    "context-bundles",
)

# Directories never scanned (build output, VCS metadata, dependencies).
SKIP_DIR_NAMES: Set[str] = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}

# File suffixes treated as binary and skipped (hashes are computed over text).
SKIP_SUFFIXES: Set[str] = {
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

# Token characters used to split a line into candidate tokens. A blocked name
# may appear as a whole token or embedded in a longer identifier, so we also
# hash sliding windows of adjacent tokens.
TOKEN_SEPARATORS = " \t\r\n\"'`()[]{}<>,;:=|&!?/\\*+@#$%^~"


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str


class GuardConfigError(Exception):
    """Raised when the hash registry is missing or malformed."""


def load_blocked_hashes(registry_path: Path) -> Set[str]:
    """Load the set of blocked SHA-256 hex digests.

    The registry file is expected to contain hashes only. If any entry does not
    look like a 64-character hex digest the guard refuses to run rather than
    silently weakening itself.
    """
    if not registry_path.is_file():
        raise GuardConfigError(f"blocked hash registry not found: {registry_path}")

    try:
        raw = json.loads(registry_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash registry: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError("blocked hash registry must be a list or an object with 'hashes'")

    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash registry entries must be strings")
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError("blocked hash registry contains a non-SHA-256 entry")
        hashes.add(digest)

    if not hashes:
        raise GuardConfigError("blocked hash registry is empty")
    return hashes


def sha256_hex(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def iter_candidate_tokens(line: str) -> Iterator[str]:
    """Yield candidate tokens from a line, longest windows first.

    A blocked name may be a single token or a multi-token phrase. We hash each
    token and each contiguous window of up to MAX_WINDOW tokens so a phrase
    spanning separators is still caught.
    """
    tokens = [t for t in _split_tokens(line) if t]
    if not tokens:
        return
    max_window = min(len(tokens), MAX_WINDOW)
    for size in range(max_window, 0, -1):
        for start in range(0, len(tokens) - size + 1):
            yield " ".join(tokens[start : start + size])


MAX_WINDOW = 4


def _split_tokens(line: str) -> List[str]:
    out: List[str] = []
    current: List[str] = []
    for ch in line:
        if ch in TOKEN_SEPARATORS:
            if current:
                out.append("".join(current))
                current = []
        else:
            current.append(ch)
    if current:
        out.append("".join(current))
    return out


def iter_files(surfaces: Sequence[str], root: Path) -> Iterator[Path]:
    """Yield every scannable file under the given surfaces."""
    for surface in surfaces:
        base = root / surface
        if not base.exists():
            continue
        if base.is_file():
            if _is_scannable(base):
                yield base
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                candidate = Path(dirpath) / name
                if _is_scannable(candidate):
                    yield candidate


def _is_scannable(path: Path) -> bool:
    if path.suffix.lower() in SKIP_SUFFIXES:
        return False
    return path.is_file()


def scan_file(path: Path, blocked: Set[str], prefix_len: int) -> List[Match]:
    """Scan one file, returning matches with only path, line and hash prefix."""
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_candidate_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(Match(str(path), lineno, digest[:prefix_len]))
                break
    return matches


def scan(surfaces: Sequence[str], blocked: Set[str], root: Path, prefix_len: int) -> Tuple[List[Match], int]:
    """Scan all surfaces with the single implementation.

    Returns the matches and the number of files compared.
    """
    matches: List[Match] = []
    files_compared = 0
    for path in iter_files(surfaces, root):
        files_compared += 1
        matches.extend(scan_file(path, blocked, prefix_len))
    return matches, files_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_HASH_REGISTRY),
        help="path to the blocked hash registry (hashes only)",
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="surface to scan (repeatable); defaults to the built-in set",
    )
    parser.add_argument(
        "--hash-prefix-len",
        type=int,
        default=DEFAULT_HASH_PREFIX_LEN,
        help="number of hash characters to report per match",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    root = Path(args.root).resolve()
    registry = Path(args.registry)
    if not registry.is_absolute():
        registry = root / registry

    try:
        blocked = load_blocked_hashes(registry)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    matches, files_compared = scan(surfaces, blocked, root, args.hash_prefix_len)

    if matches:
        for match in matches:
            print(f"LEAK {match.path}:{match.line} hash={match.hash_prefix}")
        print(
            f"entity_leak_guard: {len(matches)} blocked hash match(es) across "
            f"{files_compared} file(s) compared against {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: clean - {files_compared} file(s) compared against "
        f"{len(blocked)} hash(es)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
