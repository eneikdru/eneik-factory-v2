#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against SHA-256 digests of candidate
tokens extracted from every scanned artefact (code, prompts, logs, context
bundles). The guard never holds or prints a plaintext blocked name: the blocked
list is loaded as hashes only, and every report line carries a file path, a
line number and a hash prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched
    2 - configuration or usage error (missing hash file, unreadable path)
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

# Surfaces covered by this single implementation. Each entry is a directory or
# file glob root; the same scanner walks all of them.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "prompts",
    "logs",
    "context",
)

# File extensions treated as text artefacts. Binary artefacts are skipped
# because a digest of a binary blob is not a name leak.
TEXT_SUFFIXES: frozenset[str] = frozenset(
    {
        ".py",
        ".java",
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
        ".properties",
        ".xml",
        ".sql",
        ".html",
        ".css",
        ".sh",
        ".env",
    }
)

# Candidate token boundaries: a blocked name is matched as a whole token, not
# as a substring of a longer identifier.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: tuple[Match, ...]

    def render(self) -> str:
        lines = [
            f"files_scanned={self.files_scanned}",
            f"hashes_compared={self.hashes_compared}",
            f"matches={len(self.matches)}",
        ]
        lines.extend(m.render() for m in self.matches)
        return "\n".join(lines)


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> frozenset[str]:
    """Load blocked hashes from a JSON file.

    Accepted shapes:
        ["<hex>", ...]
        {"hashes": ["<hex>", ...]}
        {"blocked_hashes": ["<hex>", ...]}

    Only hex digests are accepted. A plaintext entry is rejected rather than
    silently hashed, so the guard can never be fed a name it would then hold.
    """
    if not path.is_file():
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(raw, dict):
        for key in ("hashes", "blocked_hashes"):
            if key in raw:
                raw = raw[key]
                break
        else:
            raise GuardConfigError(
                f"blocked hash file {path} has no 'hashes' or 'blocked_hashes' key"
            )

    if not isinstance(raw, list):
        raise GuardConfigError(f"blocked hash file {path} must contain a list of hashes")

    hashes: set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError(f"blocked hash entry is not a string in {path}")
        value = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", value):
            # Deliberately do not echo the entry: it may be a plaintext name.
            raise GuardConfigError(
                f"blocked hash file {path} contains a non-SHA-256 entry"
            )
        hashes.add(value)
    return frozenset(hashes)


def iter_text_files(roots: Sequence[Path]) -> Iterator[Path]:
    for root in roots:
        if root.is_file():
            if root.suffix.lower() in TEXT_SUFFIXES or root.name.startswith(".env"):
                yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(
                d for d in dirnames if d not in {".git", "node_modules", "target", "dist"}
            )
            for name in sorted(filenames):
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in TEXT_SUFFIXES or name.startswith(".env"):
                    yield candidate


def scan_file(path: Path, blocked: frozenset[str]) -> tuple[int, list[Match]]:
    """Scan one file. Returns (hashes_compared, matches)."""
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return 0, []

    compared = 0
    matches: list[Match] = []
    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            compared += 1
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=line_no,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return compared, matches


def scan(roots: Sequence[Path], blocked: frozenset[str]) -> ScanReport:
    files_scanned = 0
    hashes_compared = 0
    matches: list[Match] = []
    for path in iter_text_files(roots):
        files_scanned += 1
        compared, file_matches = scan_file(path, blocked)
        hashes_compared += compared
        matches.extend(file_matches)
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def resolve_roots(surfaces: Iterable[str], base: Path) -> list[Path]:
    roots: list[Path] = []
    for surface in surfaces:
        candidate = (base / surface).resolve()
        if candidate.exists():
            roots.append(candidate)
    return roots


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports path, line and hash prefix only."
    )
    parser.add_argument(
        "--hashes",
        default="docs/factory-2.0/blocked_hashes.json",
        help="JSON file containing blocked SHA-256 digests",
    )
    parser.add_argument(
        "--root",
        default=".",
        help="base directory against which surfaces are resolved",
    )
    parser.add_argument(
        "--surface",
        action="append",
        default=None,
        help="surface to scan (repeatable); defaults to the built-in surface set",
    )
    args = parser.parse_args(argv)

    base = Path(args.root).resolve()
    try:
        blocked = load_blocked_hashes((base / args.hashes).resolve())
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surface) if args.surface else DEFAULT_SURFACES
    roots = resolve_roots(surfaces, base)
    if not roots:
        print(
            "entity_leak_guard: configuration error: no scan surfaces resolved",
            file=sys.stderr,
        )
        return 2

    report = scan(roots, blocked)
    print(report.render())
    return 1 if report.matches else 0


if __name__ == "__main__":
    sys.exit(main())
