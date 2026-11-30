#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so that
a leak is detected without the guard itself ever holding or printing a real
name. The guard's own source, stdout and log output contain hashes and file
references only.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found (hard blocking gate)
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
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces the single implementation must cover: code, prompts, logs and
# context bundles. Extensions are matched case-insensitively.
DEFAULT_INCLUDE_SUFFIXES: Tuple[str, ...] = (
    ".py",
    ".java",
    ".kt",
    ".js",
    ".jsx",
    ".ts",
    ".tsx",
    ".svelte",
    ".json",
    ".yaml",
    ".yml",
    ".md",
    ".txt",
    ".log",
    ".prompt",
    ".properties",
    ".xml",
    ".sql",
    ".sh",
    ".html",
    ".css",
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

# A token is a maximal run of characters that could form a blocked name.
# We hash every candidate token and compare against the blocked hash set.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext token."""

    path: str
    line: int
    hash_prefix: str


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches


def _normalise_hash(value: str) -> str:
    return value.strip().lower()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load the blocked hash set.

    Accepts either a JSON list of hex strings or an object with a
    ``blocked_hashes`` list. Only hashes are ever read; no plaintext names.
    """
    if not path.exists():
        raise FileNotFoundError(f"blocked hash file not found: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", raw.get("hashes", []))
    elif isinstance(raw, list):
        entries = raw
    else:
        raise ValueError("blocked hash file must be a JSON list or object")
    hashes: Set[str] = set()
    for entry in entries:
        if isinstance(entry, str):
            hashes.add(_normalise_hash(entry))
        elif isinstance(entry, dict) and "sha256" in entry:
            hashes.add(_normalise_hash(str(entry["sha256"])))
    return hashes


def _iter_files(
    roots: Sequence[Path],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[Path]:
    suffixes = tuple(s.lower() for s in include_suffixes)
    excluded = set(exclude_dirs)
    for root in roots:
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in excluded]
            for name in filenames:
                candidate = Path(dirpath) / name
                if suffixes and candidate.suffix.lower() not in suffixes:
                    continue
                yield candidate


def _hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def scan_file(path: Path, blocked: Set[str]) -> Tuple[int, List[Match]]:
    """Scan one file. Returns (hashes_compared, matches)."""
    compared = 0
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return 0, matches
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            compared += 1
            digest = _hash_token(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return compared, matches


def scan(
    roots: Sequence[Path],
    blocked: Set[str],
    include_suffixes: Sequence[str] = DEFAULT_INCLUDE_SUFFIXES,
    exclude_dirs: Sequence[str] = DEFAULT_EXCLUDE_DIRS,
) -> ScanReport:
    files_scanned = 0
    hashes_compared = 0
    all_matches: List[Match] = []
    for file_path in _iter_files(roots, include_suffixes, exclude_dirs):
        files_scanned += 1
        compared, matches = scan_file(file_path, blocked)
        hashes_compared += compared
        all_matches.extend(matches)
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(all_matches),
    )


def format_report(report: ScanReport) -> str:
    """Render a report containing hashes and file references only."""
    lines: List[str] = []
    for match in report.matches:
        lines.append(
            f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}"
        )
    if report.clean:
        lines.append(
            f"entity_leak_guard: clean - {report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
    else:
        lines.append(
            f"entity_leak_guard: {len(report.matches)} blocked hash match(es) "
            f"in {report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
    return "\n".join(lines)


def _parse_args(argv: Optional[Sequence[str]]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hash-only reporting)."
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help="Path to the blocked hash set JSON.",
    )
    parser.add_argument(
        "--include-suffix",
        action="append",
        dest="include_suffixes",
        default=None,
        help="Restrict to these file suffixes (repeatable).",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        dest="exclude_dirs",
        default=None,
        help="Additional directory names to skip (repeatable).",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = _parse_args(argv)
    try:
        blocked = load_blocked_hashes(Path(args.blocked_hashes))
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    include_suffixes = (
        tuple(args.include_suffixes)
        if args.include_suffixes
        else DEFAULT_INCLUDE_SUFFIXES
    )
    exclude_dirs = (
        DEFAULT_EXCLUDE_DIRS + tuple(args.exclude_dirs)
        if args.exclude_dirs
        else DEFAULT_EXCLUDE_DIRS
    )

    roots = [Path(r) for r in args.roots]
    report = scan(roots, blocked, include_suffixes, exclude_dirs)
    print(format_report(report))
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
