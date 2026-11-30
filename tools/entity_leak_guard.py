#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository artifacts for blocked entity names without ever storing the
plaintext names. The blocklist is a set of salted SHA-256 digests; the guard
hashes candidate tokens found in scanned files and compares digests only.

The guard therefore cannot itself become the leak: its own source and its
blocklist file contain no plaintext blocked names.

Exit codes:
    0  clean scan, summary printed
    1  one or more blocked tokens found (file and line reported)
    2  usage / configuration error (e.g. scan target does not exist)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_BLOCKLIST = "tools/entity_leak_blocklist.json"

# Token pattern: entity identifiers look like ENT-001 .. ENT-086, plus generic
# word tokens so that free-form names can also be matched by digest.
TOKEN_RE = re.compile(r"[A-Za-z][A-Za-z0-9_-]{2,63}")

# Directories that are never scanned (build output, VCS metadata, deps).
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

# Binary-ish extensions skipped to avoid hashing noise.
SKIP_EXTENSIONS = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".jar",
    ".class",
    ".so",
    ".dll",
    ".exe",
    ".woff",
    ".woff2",
    ".ttf",
}


def digest(salt: str, token: str) -> str:
    """Return the salted SHA-256 hex digest of a token (case-insensitive)."""
    normalized = token.strip().lower()
    return hashlib.sha256((salt + "\x00" + normalized).encode("utf-8")).hexdigest()


@dataclass
class ScanResult:
    scanned_files: int = 0
    skipped_files: int = 0
    hits: List[Tuple[str, int, str]] = field(default_factory=list)

    @property
    def clean(self) -> bool:
        return not self.hits


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot run safely (fail loud, never silent pass)."""


class Blocklist:
    """Salted-digest-only blocklist. Never holds plaintext names."""

    def __init__(self, salt: str, digests: Iterable[str]) -> None:
        if not salt:
            raise GuardConfigError("salt must be non-empty")
        self._salt = salt
        self._digests: Set[str] = {d.lower() for d in digests if d}

    @classmethod
    def load(cls, path: Path, salt: str) -> "Blocklist":
        if not path.is_file():
            raise GuardConfigError(f"blocklist not found: {path}")
        try:
            payload = json.loads(path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as exc:
            raise GuardConfigError(f"blocklist is not valid JSON: {path}: {exc}") from exc
        raw = payload.get("digests") if isinstance(payload, dict) else None
        if not isinstance(raw, list):
            raise GuardConfigError(f"blocklist missing 'digests' list: {path}")
        return cls(salt=salt, digests=[str(item) for item in raw])

    def matches(self, token: str) -> bool:
        return digest(self._salt, token) in self._digests

    def __len__(self) -> int:
        return len(self._digests)


def _iter_files(targets: Sequence[Path]) -> Iterator[Path]:
    for target in targets:
        if target.is_file():
            yield target
            continue
        for root, dirs, files in os.walk(target):
            dirs[:] = [d for d in dirs if d not in SKIP_DIR_NAMES]
            for name in files:
                yield Path(root) / name


def _is_scannable(path: Path) -> bool:
    if path.suffix.lower() in SKIP_EXTENSIONS:
        return False
    return True


def scan(targets: Sequence[Path], blocklist: Blocklist) -> ScanResult:
    """Scan targets, returning hits as (path, line_number, token)."""
    result = ScanResult()
    for path in _iter_files(targets):
        if not _is_scannable(path):
            result.skipped_files += 1
            continue
        try:
            text = path.read_text(encoding="utf-8", errors="strict")
        except (UnicodeDecodeError, OSError):
            result.skipped_files += 1
            continue
        result.scanned_files += 1
        for lineno, line in enumerate(text.splitlines(), start=1):
            for match in TOKEN_RE.finditer(line):
                token = match.group(0)
                if blocklist.matches(token):
                    result.hits.append((str(path), lineno, token))
    return result


def _resolve_salt(cli_salt: Optional[str]) -> str:
    salt = cli_salt or os.environ.get(DEFAULT_SALT_ENV, "")
    if not salt:
        raise GuardConfigError(
            f"salt is required: pass --salt or set {DEFAULT_SALT_ENV}"
        )
    return salt


def _validate_targets(raw_targets: Sequence[str]) -> List[Path]:
    if not raw_targets:
        raise GuardConfigError("at least one scan target is required")
    resolved: List[Path] = []
    missing: List[str] = []
    for raw in raw_targets:
        path = Path(raw)
        if not path.exists():
            missing.append(raw)
        else:
            resolved.append(path)
    if missing:
        raise GuardConfigError("scan target does not exist: " + ", ".join(missing))
    return resolved


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (digest-only blocklist)."
    )
    parser.add_argument(
        "targets",
        nargs="*",
        help="Files or directories to scan (required).",
    )
    parser.add_argument(
        "--blocklist",
        default=DEFAULT_BLOCKLIST,
        help=f"Path to digest-only blocklist JSON (default: {DEFAULT_BLOCKLIST}).",
    )
    parser.add_argument(
        "--salt",
        default=None,
        help=f"Salt for digesting tokens (default: env {DEFAULT_SALT_ENV}).",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        salt = _resolve_salt(args.salt)
        targets = _validate_targets(args.targets)
        blocklist = Blocklist.load(Path(args.blocklist), salt=salt)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: ERROR: {exc}", file=sys.stderr)
        return 2

    result = scan(targets, blocklist)

    if not result.clean:
        for path, lineno, token in result.hits:
            print(f"LEAK {path}:{lineno}: blocked token detected", file=sys.stderr)
        print(
            f"entity_leak_guard: FAILED: {len(result.hits)} hit(s) across "
            f"{result.scanned_files} scanned file(s)",
            file=sys.stderr,
        )
        return 1

    print(
        "entity_leak_guard: OK: "
        f"scanned={result.scanned_files} "
        f"skipped={result.skipped_files} "
        f"blocklist_digests={len(blocklist)} "
        f"hits=0"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
