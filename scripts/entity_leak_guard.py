#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: it only ever
loads pre-computed hashes and reports file path, line number and a short
hash prefix of the match.

Exit codes:
    0  clean tree
    1  at least one blocked hash matched
    2  configuration / usage error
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
DEFAULT_BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json"

# Surfaces covered by the single implementation: code, prompts, logs, context bundles.
DEFAULT_INCLUDE_SUFFIXES = (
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
    ".sh",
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
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class Match:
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


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load pre-computed SHA-256 hashes. Never accepts plaintext names."""
    if not path.is_file():
        raise SystemExit(f"entity_leak_guard: blocked hash file not found: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        entries = raw.get("hashes", raw.get("blocked_hashes", []))
    else:
        entries = raw
    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise SystemExit("entity_leak_guard: blocked hash entries must be strings")
        value = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", value):
            raise SystemExit(
                "entity_leak_guard: blocked hash entries must be 64-char hex SHA-256 "
                "digests (plaintext names are not accepted)"
            )
        hashes.add(value)
    return hashes


def iter_files(root: Path, include_suffixes: Sequence[str]) -> Iterator[Path]:
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in DEFAULT_EXCLUDE_DIRS)
        for name in sorted(filenames):
            path = Path(dirpath) / name
            if path.suffix.lower() in include_suffixes:
                yield path


def scan_file(path: Path, blocked: Set[str], root: Path) -> List[Match]:
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches
    rel = str(path.relative_to(root))
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(Match(rel, lineno, digest[:HASH_PREFIX_LEN]))
    return matches


def scan(root: Path, blocked: Set[str], include_suffixes: Sequence[str]) -> ScanReport:
    files_scanned = 0
    matches: List[Match] = []
    for path in iter_files(root, include_suffixes):
        files_scanned += 1
        matches.extend(scan_file(path, blocked, root))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked),
        matches=tuple(matches),
    )


def render(report: ScanReport) -> str:
    lines: List[str] = []
    if report.clean:
        lines.append(
            f"entity_leak_guard: clean - {report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
        return "\n".join(lines)
    lines.append(
        f"entity_leak_guard: {len(report.matches)} blocked hash match(es) across "
        f"{report.files_scanned} files scanned, {report.hashes_compared} hashes compared"
    )
    for match in report.matches:
        lines.append(f"  {match.path}:{match.line} sha256:{match.hash_prefix}")
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument("--root", default=".", help="tree to scan (default: .)")
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help=f"JSON file of SHA-256 hashes (default: {DEFAULT_BLOCKED_HASHES})",
    )
    parser.add_argument(
        "--include-suffix",
        action="append",
        dest="include_suffixes",
        help="file suffix to scan (repeatable; defaults cover code, prompts, logs, context bundles)",
    )
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    blocked_path = Path(args.blocked_hashes)
    if not blocked_path.is_absolute():
        blocked_path = root / blocked_path

    blocked = load_blocked_hashes(blocked_path)
    suffixes = tuple(args.include_suffixes) if args.include_suffixes else DEFAULT_INCLUDE_SUFFIXES
    report = scan(root, blocked, suffixes)
    print(render(report))
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
