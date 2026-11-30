#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocked-name
registry stores only hashes, and all output is limited to file path, line
number and a short hash prefix.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found
    2 - configuration or usage error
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

HASH_PREFIX_LEN = 12
DEFAULT_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces covered by the single implementation: code, prompts, logs, context bundles.
DEFAULT_INCLUDE_SUFFIXES = (
    ".py",
    ".java",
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

DEFAULT_EXCLUDE_DIRS = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
    ".eneik",
}

# A token is a maximal run of characters that could form a blocked name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_@.\-]{3,}")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


class GuardConfigError(Exception):
    """Raised when the blocked-hash registry is missing or malformed."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> Set[str]:
    """Load blocked hashes. The registry stores hashes only, never plaintext."""
    if not registry_path.is_file():
        raise GuardConfigError(f"blocked hash registry not found: {registry_path}")
    try:
        raw = json.loads(registry_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked hash registry is not valid JSON: {exc}") from exc

    entries: Iterable[object]
    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError("blocked hash registry must be a list or an object with 'blocked_hashes'")

    hashes: Set[str] = set()
    for entry in entries:
        if isinstance(entry, str):
            candidate = entry
        elif isinstance(entry, dict) and isinstance(entry.get("sha256"), str):
            candidate = entry["sha256"]
        else:
            raise GuardConfigError("each blocked hash entry must be a hex string or an object with 'sha256'")
        candidate = candidate.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", candidate):
            raise GuardConfigError("blocked hash entries must be 64-character lowercase hex SHA-256 digests")
        hashes.add(candidate)

    if not hashes:
        raise GuardConfigError("blocked hash registry is empty")
    return hashes


def iter_target_files(roots: Sequence[Path], include_suffixes: Sequence[str]) -> Iterator[Path]:
    for root in roots:
        if root.is_file():
            yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in DEFAULT_EXCLUDE_DIRS)
            for name in sorted(filenames):
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in include_suffixes:
                    yield candidate


def scan_file(path: Path, blocked: Set[str]) -> Iterator[Match]:
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return
    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(path=str(path), line=line_no, hash_prefix=digest[:HASH_PREFIX_LEN])


def run_scan(roots: Sequence[Path], blocked: Set[str], include_suffixes: Sequence[str]) -> Tuple[List[Match], int]:
    matches: List[Match] = []
    files_scanned = 0
    for path in iter_target_files(roots, include_suffixes):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard scanner")
    parser.add_argument(
        "paths",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory)",
    )
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_REGISTRY),
        help=f"Path to the blocked hash registry (default: {DEFAULT_REGISTRY})",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        blocked = load_blocked_hashes(Path(args.registry))
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    roots = [Path(p) for p in args.paths]
    matches, files_scanned = run_scan(roots, blocked, DEFAULT_INCLUDE_SUFFIXES)

    for match in matches:
        print(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")

    if matches:
        print(
            f"entity_leak_guard: {len(matches)} blocked hash match(es) across "
            f"{files_scanned} file(s) compared against {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: clean - {files_scanned} file(s) compared against "
        f"{len(blocked)} blocked hash(es)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
