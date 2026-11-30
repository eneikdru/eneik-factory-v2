#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Scans a target tree for blocked entity names without ever storing those names
in plaintext. The blocklist file contains only salted SHA-256 digests, one per
line, in the form:

    <salt_hex>:<digest_hex>

The guard tokenises every scanned file, hashes each candidate token with each
configured salt, and compares the resulting digest against the blocklist. A
match is reported as ``path:line`` and the process exits non-zero.

Exit codes:
    0  clean scan (summary printed)
    1  at least one blocked token found
    2  usage / configuration / missing-target error (fail loudly)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, Sequence

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_ERROR = 2

# Candidate token: word-ish runs, plus dotted/underscored identifiers.
_TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{1,127}")

# Directories never worth scanning; keeps the run fast and deterministic.
_SKIP_DIRS = frozenset(
    {".git", "node_modules", "target", "build", "dist", ".venv", "__pycache__"}
)

# Binary-ish suffixes skipped by default.
_SKIP_SUFFIXES = frozenset(
    {
        ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".pdf", ".zip",
        ".gz", ".jar", ".class", ".so", ".dylib", ".dll", ".woff", ".woff2",
        ".ttf", ".eot", ".mp4", ".mp3",
    }
)


@dataclass(frozen=True)
class BlocklistEntry:
    salt: bytes
    digest: str


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    digest: str


def _digest(salt: bytes, token: str) -> str:
    return hashlib.sha256(salt + token.encode("utf-8")).hexdigest()


def load_blocklist(path: Path) -> list[BlocklistEntry]:
    """Load ``salt_hex:digest_hex`` lines. Raises on malformed input."""
    if not path.is_file():
        raise FileNotFoundError(f"blocklist not found: {path}")

    entries: list[BlocklistEntry] = []
    for lineno, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        salt_hex, sep, digest_hex = line.partition(":")
        if not sep or len(digest_hex) != 64:
            raise ValueError(f"malformed blocklist entry at {path}:{lineno}")
        try:
            salt = bytes.fromhex(salt_hex)
            bytes.fromhex(digest_hex)
        except ValueError as exc:
            raise ValueError(f"malformed blocklist entry at {path}:{lineno}") from exc
        entries.append(BlocklistEntry(salt=salt, digest=digest_hex.lower()))

    if not entries:
        raise ValueError(f"blocklist is empty: {path}")
    return entries


def iter_files(root: Path) -> Iterator[Path]:
    if root.is_file():
        yield root
        return
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in _SKIP_DIRS)
        for name in sorted(filenames):
            candidate = Path(dirpath) / name
            if candidate.suffix.lower() in _SKIP_SUFFIXES:
                continue
            yield candidate


def scan_file(path: Path, entries: Sequence[BlocklistEntry]) -> Iterator[Finding]:
    try:
        text = path.read_text(encoding="utf-8", errors="strict")
    except (UnicodeDecodeError, OSError):
        return

    for lineno, line in enumerate(text.splitlines(), 1):
        for token in _TOKEN_RE.findall(line):
            for entry in entries:
                if _digest(entry.salt, token) == entry.digest:
                    yield Finding(path=str(path), line=lineno, digest=entry.digest)


def scan(root: Path, entries: Sequence[BlocklistEntry]) -> tuple[list[Finding], int]:
    findings: list[Finding] = []
    scanned = 0
    for file_path in iter_files(root):
        scanned += 1
        findings.extend(scan_file(file_path, entries))
    return findings, scanned


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (digest-only blocklist)."
    )
    parser.add_argument(
        "--target",
        action="append",
        required=True,
        help="File or directory to scan (repeatable).",
    )
    parser.add_argument(
        "--blocklist",
        required=True,
        help="Path to the salted-digest blocklist file.",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = _build_parser().parse_args(list(argv) if argv is not None else None)

    try:
        entries = load_blocklist(Path(args.blocklist))
    except (FileNotFoundError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return EXIT_ERROR

    targets = [Path(t) for t in args.target]
    missing = [str(t) for t in targets if not t.exists()]
    if missing:
        for path in missing:
            print(f"entity_leak_guard: scan target does not exist: {path}", file=sys.stderr)
        return EXIT_ERROR

    all_findings: list[Finding] = []
    total_scanned = 0
    for target in targets:
        findings, scanned = scan(target, entries)
        all_findings.extend(findings)
        total_scanned += scanned

    if all_findings:
        for finding in all_findings:
            print(f"LEAK {finding.path}:{finding.line} digest={finding.digest}")
        print(
            f"entity_leak_guard: {len(all_findings)} blocked token(s) found "
            f"across {total_scanned} scanned artifact(s)",
            file=sys.stderr,
        )
        return EXIT_LEAK

    print(
        f"entity_leak_guard: clean - scanned {total_scanned} artifact(s) "
        f"against {len(entries)} digest(s)"
    )
    return EXIT_CLEAN


if __name__ == "__main__":
    sys.exit(main())
