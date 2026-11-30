#!/usr/bin/env python3
"""Blind SHA-256 leak guard scanner.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
name. The guard's source, stdout and log output contain hashes and file
references only.

Exit codes:
    0 - clean tree, no blocked hash token found
    1 - at least one blocked hash token found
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
from typing import Iterable, Iterator, Sequence

HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation. Each entry is a directory or
# file path relative to the repository root; the same scanner walks all of them.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context-bundles",
)

# Directories that never contain product artefacts worth scanning.
SKIP_DIR_NAMES: frozenset[str] = frozenset(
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

# Binary-ish suffixes we do not attempt to decode as text.
SKIP_SUFFIXES: frozenset[str] = frozenset(
    {
        ".png",
        ".jpg",
        ".jpeg",
        ".gif",
        ".webp",
        ".ico",
        ".pdf",
        ".zip",
        ".gz",
        ".jar",
        ".class",
        ".woff",
        ".woff2",
        ".ttf",
        ".eot",
    }
)

# A token is any run of non-whitespace, non-quote characters. We hash each
# candidate token and compare digests; the plaintext never leaves this loop.
TOKEN_RE = re.compile(r"[^\s\"'`<>(){}\[\],;]+")


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Holds no plaintext, only a digest prefix."""

    path: str
    line: int
    hash_prefix: str


@dataclass(frozen=True)
class ScanReport:
    """Aggregate result of a scan. Counts only, no plaintext."""

    files_scanned: int
    hashes_compared: int
    matches: tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches


def _sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(source: Path) -> frozenset[str]:
    """Load blocked-name hashes from a JSON file.

    The file is expected to contain a list of SHA-256 hex digests (already
    hashed upstream) or, for local development only, a list of plaintext
    names that are hashed here and immediately discarded. The returned set
    contains digests only.
    """
    raw = json.loads(source.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", raw.get("blocked", []))
    else:
        entries = raw
    if not isinstance(entries, list):
        raise ValueError("blocked hash source must be a list or an object with 'blocked_hashes'")

    digests: set[str] = set()
    for entry in entries:
        if not isinstance(entry, str) or not entry:
            continue
        lowered = entry.lower()
        if len(lowered) == 64 and all(c in "0123456789abcdef" for c in lowered):
            digests.add(lowered)
        else:
            # Plaintext input: hash it and drop the plaintext immediately.
            digests.add(_sha256_hex(entry))
    return frozenset(digests)


def _iter_files(root: Path, surfaces: Sequence[str]) -> Iterator[Path]:
    for surface in surfaces:
        base = root / surface
        if not base.exists():
            continue
        if base.is_file():
            yield base
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def _iter_tokens(line: str) -> Iterable[str]:
    for match in TOKEN_RE.finditer(line):
        token = match.group(0)
        if token:
            yield token


def scan(root: Path, surfaces: Sequence[str], blocked: frozenset[str]) -> ScanReport:
    """Scan every surface with the same implementation.

    Returns a report containing only file paths, line numbers and hash
    prefixes. Plaintext blocked names are never stored or printed.
    """
    files_scanned = 0
    hashes_compared = 0
    matches: list[Match] = []

    for path in _iter_files(root, surfaces):
        try:
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        files_scanned += 1
        rel = path.relative_to(root).as_posix()
        for lineno, line in enumerate(text.splitlines(), start=1):
            for token in _iter_tokens(line):
                digest = _sha256_hex(token)
                hashes_compared += 1
                if digest in blocked:
                    matches.append(
                        Match(
                            path=rel,
                            line=lineno,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
                    )

    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def format_report(report: ScanReport) -> str:
    """Render a report containing hashes and file references only."""
    lines: list[str] = []
    for match in report.matches:
        lines.append(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")
    if report.clean:
        lines.append(
            f"OK: {report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared, 0 matches"
        )
    else:
        lines.append(
            f"FAIL: {len(report.matches)} match(es) across "
            f"{report.files_scanned} files, {report.hashes_compared} hashes compared"
        )
    return "\n".join(lines)


def _parse_args(argv: Sequence[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard scanner (hashes only, never plaintext)."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="Repository root to scan (default: current directory).",
    )
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        help="Path to a JSON file of blocked SHA-256 digests (or plaintext names to hash).",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="Surface to scan; repeatable. Defaults to code, prompts, logs and context bundles.",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(sys.argv[1:] if argv is None else argv)
    root = Path(args.root).resolve()
    blocked_source = Path(args.blocked_hashes)
    if not blocked_source.is_absolute():
        blocked_source = root / blocked_source

    try:
        blocked = load_blocked_hashes(blocked_source)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        # Never echo the source contents; only the failure class and path.
        print(f"ERROR: cannot load blocked hashes from {blocked_source}: {type(exc).__name__}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    report = scan(root, surfaces, blocked)
    print(format_report(report))
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
