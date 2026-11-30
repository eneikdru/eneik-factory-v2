#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocked-name
list is stored only as digests, and matches are reported as
``<path>:<line>:<hash-prefix>``.

Exit codes:
    0 - clean tree, no blocked digest found
    1 - at least one blocked digest found
    2 - usage / configuration error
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
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12

# Candidate token boundaries: split on anything that is not a word char,
# dot, dash or slash so identifiers, dotted names and paths are covered.
TOKEN_SPLIT_RE = re.compile(r"[^A-Za-z0-9_.\-/]+")

DEFAULT_EXCLUDED_DIRS = {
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

DEFAULT_EXCLUDED_SUFFIXES = {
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
}


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}:{self.hash_prefix}"


@dataclass
class ScanReport:
    files_scanned: int = 0
    hashes_compared: int = 0
    matches: List[Match] = field(default_factory=list)

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines = [
            f"files_scanned={self.files_scanned}",
            f"hashes_compared={self.hashes_compared}",
            f"matches={len(self.matches)}",
        ]
        for match in self.matches:
            lines.append(match.render())
        return "\n".join(lines)


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load blocked-name digests.

    Accepts either a JSON array of hex digests or a newline-delimited file of
    hex digests. Plaintext names are never accepted here on purpose: the guard
    must not be able to print what it is looking for.
    """
    raw = path.read_text(encoding="utf-8")
    stripped = raw.strip()
    if not stripped:
        return set()
    if stripped.startswith("["):
        values = json.loads(stripped)
        if not isinstance(values, list):
            raise ValueError("blocked hash file must contain a JSON array")
        candidates = [str(v) for v in values]
    else:
        candidates = [line.strip() for line in stripped.splitlines()]
    hashes: Set[str] = set()
    for candidate in candidates:
        if not candidate or candidate.startswith("#"):
            continue
        lowered = candidate.lower()
        if not re.fullmatch(r"[0-9a-f]{64}", lowered):
            raise ValueError("blocked hash entries must be 64-char hex digests")
        hashes.add(lowered)
    return hashes


def iter_files(
    roots: Sequence[Path],
    excluded_dirs: Set[str],
    excluded_suffixes: Set[str],
) -> Iterator[Path]:
    for root in roots:
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in excluded_dirs]
            for filename in filenames:
                candidate = Path(dirpath) / filename
                if candidate.suffix.lower() in excluded_suffixes:
                    continue
                yield candidate


def iter_tokens(line: str) -> Iterator[str]:
    for token in TOKEN_SPLIT_RE.split(line):
        if token:
            yield token


def scan_file(path: Path, blocked: Set[str]) -> Tuple[int, List[Match]]:
    """Scan one file. Returns (hashes_compared, matches)."""
    compared = 0
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return 0, matches
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_tokens(line):
            digest = sha256_hex(token)
            compared += 1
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
    excluded_dirs: Set[str] = DEFAULT_EXCLUDED_DIRS,
    excluded_suffixes: Set[str] = DEFAULT_EXCLUDED_SUFFIXES,
) -> ScanReport:
    report = ScanReport()
    for path in iter_files(roots, excluded_dirs, excluded_suffixes):
        compared, matches = scan_file(path, blocked)
        report.files_scanned += 1
        report.hashes_compared += compared
        report.matches.extend(matches)
    return report


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and file references only."
    )
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        type=Path,
        help="Path to a JSON array or newline-delimited file of SHA-256 digests.",
    )
    parser.add_argument(
        "--root",
        action="append",
        dest="roots",
        type=Path,
        default=None,
        help="Root path to scan (repeatable). Defaults to the current directory.",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        dest="excluded_dirs",
        default=None,
        help="Directory name to skip (repeatable).",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(list(argv) if argv is not None else None)
    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2
    roots = args.roots or [Path(".")]
    excluded_dirs = set(DEFAULT_EXCLUDED_DIRS)
    if args.excluded_dirs:
        excluded_dirs.update(args.excluded_dirs)
    report = scan(roots, blocked, excluded_dirs=excluded_dirs)
    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
