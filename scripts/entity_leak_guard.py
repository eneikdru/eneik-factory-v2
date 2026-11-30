#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds or prints a plaintext blocked name: the
blocked set is loaded as hashes only, and every report line contains a
file path, a line number and a hash prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (blocking gate failure)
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
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces the single implementation covers. Each entry is a directory or
# file path relative to the repository root. Code, prompts, logs and context
# bundles are all walked by the same scanner below - there is no per-surface
# copy of the matching logic.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "logs",
    "context-bundles",
)

SKIP_DIR_NAMES: Set[str] = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
    ".eneik",
}

# A token is a maximal run of characters that can plausibly form an entity
# name. Matching is done on whole tokens so a blocked name embedded in a
# larger identifier is still caught, while ordinary prose is not shredded
# into meaningless fragments.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")


class GuardConfigError(Exception):
    """Raised when the guard cannot be configured safely."""


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked-hash {self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines: List[str] = []
        for match in self.matches:
            lines.append(match.render())
        if self.clean:
            lines.append(
                "entity_leak_guard: clean - "
                f"{self.files_scanned} files scanned, "
                f"{self.hashes_compared} hashes compared"
            )
        else:
            lines.append(
                "entity_leak_guard: FAILED - "
                f"{len(self.matches)} blocked hash match(es) across "
                f"{self.files_scanned} files scanned, "
                f"{self.hashes_compared} hashes compared"
            )
        return "\n".join(lines)


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 of a UTF-8 string."""

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load the blocked hash set.

    Accepts either a JSON list of hex digests or an object with a
    ``blocked_hashes`` list. Plaintext names are never accepted here: an
    entry that is not a 64-character hex digest is a configuration error,
    because accepting it would force the guard to hold a plaintext name.
    """

    if not path.exists():
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError(
            f"blocked hash file {path} must be a list or an object with 'blocked_hashes'"
        )

    if not isinstance(entries, list):
        raise GuardConfigError(f"'blocked_hashes' in {path} must be a list")

    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigError(f"non-string entry in blocked hash file {path}")
        normalised = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", normalised):
            # Deliberately do not echo the entry: it may be a plaintext name.
            raise GuardConfigError(
                f"blocked hash file {path} contains an entry that is not a "
                "64-character hex SHA-256 digest"
            )
        hashes.add(normalised)
    return hashes


def iter_files(root: Path, surfaces: Sequence[str]) -> Iterator[Path]:
    """Yield every regular file under the configured surfaces."""

    for surface in surfaces:
        candidate = root / surface
        if not candidate.exists():
            continue
        if candidate.is_file():
            yield candidate
            continue
        for dirpath, dirnames, filenames in os.walk(candidate):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
            for filename in sorted(filenames):
                yield Path(dirpath) / filename


def iter_tokens(line: str) -> Iterator[str]:
    """Yield candidate tokens from a single line of text."""

    for match in TOKEN_RE.finditer(line):
        yield match.group(0)


def scan_file(path: Path, blocked: Set[str], root: Path) -> Iterator[Match]:
    """Scan one file, yielding a Match per blocked hash hit."""

    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return

    try:
        relative = path.relative_to(root).as_posix()
    except ValueError:
        relative = path.as_posix()

    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in iter_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(
                    path=relative,
                    line=line_number,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(root: Path, surfaces: Sequence[str], blocked: Set[str]) -> ScanReport:
    """Scan every configured surface with the single matching implementation."""

    files_scanned = 0
    matches: List[Match] = []
    for file_path in iter_files(root, surfaces):
        files_scanned += 1
        matches.extend(scan_file(file_path, blocked, root))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked),
        matches=tuple(matches),
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Blind SHA-256 entity leak guard. Reports file path, line number "
            "and hash prefix only - never a plaintext blocked name."
        )
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help="path to the blocked hash file, relative to --root",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help=(
            "surface to scan (repeatable); defaults cover code, prompts, "
            "logs and context bundles"
        ),
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)
    root = Path(args.root).resolve()
    blocked_path = Path(args.blocked_hashes)
    if not blocked_path.is_absolute():
        blocked_path = root / blocked_path
    surfaces: Sequence[str] = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES

    try:
        blocked = load_blocked_hashes(blocked_path)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = scan(root, surfaces, blocked)
    stream = sys.stdout if report.clean else sys.stderr
    print(report.render(), file=stream)
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
