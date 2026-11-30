#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocked-name
registry stores hashes only, and all output is limited to file path, line
number and a short hash prefix.

Exit codes:
    0 - clean tree; report states how many files and hashes were compared
    1 - at least one blocked hash matched
    2 - configuration or usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, Sequence

HASH_PREFIX_LEN = 12
DEFAULT_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_TARGETS = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "logs",
    "context",
    "contexts",
)
SKIP_DIR_NAMES = frozenset(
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
MAX_BYTES_PER_FILE = 8 * 1024 * 1024


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Sequence[Match]

    @property
    def clean(self) -> bool:
        return not self.matches


def sha256_hex(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> list[str]:
    """Load blocked hashes. The registry holds hashes only, never plaintext."""
    if not registry_path.is_file():
        raise FileNotFoundError(f"blocked hash registry not found: {registry_path}")
    raw = json.loads(registry_path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", raw.get("hashes", []))
    elif isinstance(raw, list):
        entries = raw
    else:
        raise ValueError("blocked hash registry must be a list or an object with 'blocked_hashes'")

    hashes: list[str] = []
    for entry in entries:
        value = entry.get("sha256") if isinstance(entry, dict) else entry
        if not isinstance(value, str):
            raise ValueError("each blocked hash entry must be a hex string or an object with 'sha256'")
        normalized = value.strip().lower()
        if len(normalized) != 64 or any(c not in "0123456789abcdef" for c in normalized):
            raise ValueError("blocked hash entries must be 64-character lowercase hex SHA-256 digests")
        hashes.append(normalized)
    return hashes


def iter_candidate_files(targets: Iterable[str], root: Path) -> Iterator[Path]:
    for target in targets:
        base = (root / target).resolve()
        if not base.exists():
            continue
        if base.is_file():
            yield base
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                yield Path(dirpath) / name


def read_text_lines(path: Path) -> list[str] | None:
    try:
        if path.stat().st_size > MAX_BYTES_PER_FILE:
            return None
        data = path.read_bytes()
    except OSError:
        return None
    if b"\x00" in data:
        return None
    try:
        return data.decode("utf-8").splitlines()
    except UnicodeDecodeError:
        return None


def scan(targets: Sequence[str], blocked_hashes: Sequence[str], root: Path) -> ScanReport:
    """Single implementation covering code, prompts, logs and context bundles."""
    blocked = set(blocked_hashes)
    matches: list[Match] = []
    files_scanned = 0
    hashes_compared = 0

    for path in iter_candidate_files(targets, root):
        lines = read_text_lines(path)
        if lines is None:
            continue
        files_scanned += 1
        rel = _relative(path, root)
        for lineno, line in enumerate(lines, start=1):
            for token in _candidate_tokens(line):
                hashes_compared += 1
                digest = sha256_hex(token)
                if digest in blocked:
                    matches.append(Match(rel, lineno, digest[:HASH_PREFIX_LEN]))

    return ScanReport(files_scanned, hashes_compared, matches)


def _candidate_tokens(line: str) -> Iterator[str]:
    """Yield whole-line and whitespace-delimited tokens for hash comparison."""
    stripped = line.strip()
    if not stripped:
        return
    yield stripped
    for token in stripped.split():
        if token != stripped:
            yield token


def _relative(path: Path, root: Path) -> str:
    try:
        return str(path.resolve().relative_to(root.resolve()))
    except ValueError:
        return str(path)


def format_report(report: ScanReport) -> str:
    lines = [
        f"entity_leak_guard: files_scanned={report.files_scanned} "
        f"hashes_compared={report.hashes_compared} matches={len(report.matches)}"
    ]
    for match in report.matches:
        lines.append(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard scanner")
    parser.add_argument("--registry", default=str(DEFAULT_REGISTRY), help="blocked hash registry (JSON)")
    parser.add_argument("--root", default=".", help="repository root")
    parser.add_argument(
        "--target",
        action="append",
        dest="targets",
        help="path to scan (repeatable); defaults to code, prompts, logs and context bundles",
    )
    args = parser.parse_args(argv)

    root = Path(args.root)
    targets = tuple(args.targets) if args.targets else DEFAULT_TARGETS

    try:
        blocked_hashes = load_blocked_hashes(Path(args.registry))
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = scan(targets, blocked_hashes, root)
    print(format_report(report))
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
