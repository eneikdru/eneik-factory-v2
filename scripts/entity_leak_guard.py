#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact
surface (source code, prompts, logs, context bundles) using a single
implementation. The guard never holds, prints or logs a plaintext blocked
name: it only ever handles digests, file paths, line numbers and hash
prefixes.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash matched (leak detected)
    2 - configuration / usage error (missing hash file, bad arguments)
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

HASH_PREFIX_LENGTH = 12

# Surfaces covered by the single scanner implementation. Each entry is a
# (glob-root, set-of-suffixes) pair; the same scan routine walks all of them.
DEFAULT_SURFACES: Tuple[Tuple[str, Tuple[str, ...]], ...] = (
    ("src", (".java", ".kt", ".properties", ".yml", ".yaml", ".json", ".xml")),
    ("scripts", (".py", ".sh")),
    ("docs", (".md", ".json", ".yaml", ".yml", ".txt")),
    ("prompts", (".md", ".txt", ".json", ".yaml", ".yml")),
    ("logs", (".log", ".txt", ".jsonl")),
    ("context", (".md", ".txt", ".json", ".yaml", ".yml")),
    ("context-bundles", (".md", ".txt", ".json", ".yaml", ".yml")),
)

DEFAULT_HASH_FILE = "docs/factory-2.0/blocked_hashes.json"

# Directories that are never product artefacts and must not be scanned.
EXCLUDED_DIR_NAMES: Set[str] = {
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

# A token is any run of word characters, dashes, dots or slashes. We hash
# candidate tokens rather than whole lines so that a blocked name embedded in
# prose, a log line or a JSON string is still detected.
TOKEN_PATTERN = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-/]{2,}")


@dataclass(frozen=True)
class Match:
    """A single leak finding. Contains no plaintext blocked name."""

    path: str
    line_number: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    """Aggregate result of a scan. Contains no plaintext blocked name."""

    files_scanned: int
    hashes_compared: int
    matches: Tuple[Match, ...]

    @property
    def leaked(self) -> bool:
        return bool(self.matches)

    def render(self) -> str:
        lines: List[str] = []
        for match in self.matches:
            lines.append(match.render())
        if self.leaked:
            lines.append(
                f"LEAK DETECTED: {len(self.matches)} match(es) across "
                f"{self.files_scanned} file(s); {self.hashes_compared} hash(es) compared."
            )
        else:
            lines.append(
                f"CLEAN: {self.files_scanned} file(s) scanned; "
                f"{self.hashes_compared} hash(es) compared; 0 match(es)."
            )
        return "\n".join(lines)


class GuardConfigurationError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 digest of ``value``."""

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(hash_file: Path) -> Set[str]:
    """Load the set of blocked SHA-256 digests from ``hash_file``.

    The file is expected to be a JSON array of hex digests, or a JSON object
    with a ``hashes`` array. Only digests are ever read; no plaintext name is
    present in the file by construction.
    """

    if not hash_file.is_file():
        raise GuardConfigurationError(
            f"blocked hash file not found: {hash_file.as_posix()}"
        )
    try:
        raw = json.loads(hash_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigurationError(
            f"cannot read blocked hash file {hash_file.as_posix()}: {exc.__class__.__name__}"
        ) from exc

    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigurationError(
            f"blocked hash file {hash_file.as_posix()} must contain a JSON array or an object with a 'hashes' array"
        )

    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigurationError(
                f"blocked hash file {hash_file.as_posix()} contains a non-string entry"
            )
        normalised = entry.strip().lower()
        if len(normalised) != 64 or any(c not in "0123456789abcdef" for c in normalised):
            raise GuardConfigurationError(
                f"blocked hash file {hash_file.as_posix()} contains an entry that is not a SHA-256 hex digest"
            )
        hashes.add(normalised)
    return hashes


def _is_excluded(path: Path, root: Path) -> bool:
    try:
        relative = path.relative_to(root)
    except ValueError:
        return True
    return any(part in EXCLUDED_DIR_NAMES for part in relative.parts)


def iter_surface_files(root: Path, surfaces: Sequence[Tuple[str, Tuple[str, ...]]]) -> Iterator[Path]:
    """Yield every file belonging to any configured surface, once each."""

    seen: Set[Path] = set()
    for surface_root, suffixes in surfaces:
        base = root / surface_root
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = sorted(d for d in dirnames if d not in EXCLUDED_DIR_NAMES)
            for filename in sorted(filenames):
                candidate = Path(dirpath) / filename
                if candidate.suffix.lower() not in suffixes:
                    continue
                if _is_excluded(candidate, root):
                    continue
                resolved = candidate.resolve()
                if resolved in seen:
                    continue
                seen.add(resolved)
                yield candidate


def scan_file(path: Path, root: Path, blocked_hashes: Set[str]) -> List[Match]:
    """Scan a single file for any blocked hash. Returns matches only."""

    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    relative = path.relative_to(root).as_posix()
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_PATTERN.findall(line):
            digest = sha256_hex(token)
            if digest in blocked_hashes:
                matches.append(
                    Match(
                        path=relative,
                        line_number=line_number,
                        hash_prefix=digest[:HASH_PREFIX_LENGTH],
                    )
                )
    return matches


def scan(
    root: Path,
    blocked_hashes: Set[str],
    surfaces: Sequence[Tuple[str, Tuple[str, ...]]] = DEFAULT_SURFACES,
) -> ScanReport:
    """Scan every configured surface under ``root`` with one implementation."""

    files_scanned = 0
    matches: List[Match] = []
    for path in iter_surface_files(root, surfaces):
        files_scanned += 1
        matches.extend(scan_file(path, root, blocked_hashes))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked_hashes),
        matches=tuple(matches),
    )


def _parse_args(argv: Optional[Sequence[str]]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: detects blocked names by digest only."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--hash-file",
        default=DEFAULT_HASH_FILE,
        help=f"path to the blocked hash file, relative to --root (default: {DEFAULT_HASH_FILE})",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = _parse_args(argv)
    root = Path(args.root).resolve()
    hash_file = (root / args.hash_file).resolve()

    try:
        blocked_hashes = load_blocked_hashes(hash_file)
    except GuardConfigurationError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = scan(root, blocked_hashes)
    print(report.render())
    return 1 if report.leaked else 0


if __name__ == "__main__":
    sys.exit(main())
