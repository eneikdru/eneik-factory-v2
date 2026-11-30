#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds, prints or logs a plaintext blocked name:
the only material it ever emits is a file path, a line number and a hash
prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (blocking gate)
    2 - configuration or usage error (fail closed)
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
DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. One scanner, one hash table, many surfaces.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "prompts",
    "logs",
    "context",
    "context-bundles",
)

SKIP_DIR_NAMES = frozenset(
    {
        ".git",
        ".eneik",
        "node_modules",
        "target",
        "build",
        "dist",
        "__pycache__",
        ".venv",
        "venv",
    }
)

# A token is a maximal run of identifier-ish characters. Hashing is done on
# the normalised token, so the guard never needs the plaintext name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")


def normalise(token: str) -> str:
    """Canonical form used on both sides of the comparison."""
    return token.strip().lower()


def sha256_hex(token: str) -> str:
    return hashlib.sha256(normalise(token).encode("utf-8")).hexdigest()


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
    """Raised when the blocked-hash table cannot be trusted."""


def load_blocked_hashes(path: Path) -> frozenset[str]:
    """Load the blocked hash table.

    Accepts either a JSON list of hex digests or an object with a
    ``blocked_hashes`` list. Anything else fails closed.
    """
    if not path.is_file():
        raise GuardConfigError(f"blocked hash table not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise GuardConfigError(f"blocked hash table unreadable: {path}") from exc

    if isinstance(raw, dict):
        raw = raw.get("blocked_hashes", [])
    if not isinstance(raw, list):
        raise GuardConfigError("blocked hash table must be a list of hex digests")

    hashes: set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash table contains a non-string entry")
        digest = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise GuardConfigError("blocked hash table contains a malformed digest")
        hashes.add(digest)
    return frozenset(hashes)


def iter_files(roots: Sequence[Path]) -> Iterator[Path]:
    for root in roots:
        if root.is_file():
            yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
            for name in sorted(filenames):
                yield Path(dirpath) / name


def scan_file(path: Path, blocked: frozenset[str]) -> Iterator[Match]:
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(
                    path=str(path),
                    line=lineno,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(roots: Iterable[Path], blocked: frozenset[str]) -> ScanReport:
    files = 0
    matches: list[Match] = []
    for path in iter_files(list(roots)):
        files += 1
        matches.extend(scan_file(path, blocked))
    return ScanReport(
        files_scanned=files,
        hashes_compared=len(blocked),
        matches=tuple(matches),
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (hashes only, never names)."
    )
    parser.add_argument(
        "--blocked-hashes",
        type=Path,
        default=DEFAULT_BLOCKED_HASHES,
        help="JSON file holding the blocked SHA-256 digests",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        default=None,
        help="path to scan; repeatable; defaults to the standard surfaces",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return 2

    roots = [Path(p) for p in (args.surfaces or DEFAULT_SURFACES)]
    report = scan(roots, blocked)
    print(report.render())
    return 1 if report.matches else 0


if __name__ == "__main__":
    raise SystemExit(main())
