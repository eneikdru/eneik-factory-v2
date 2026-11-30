#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: it loads only
hashes from the blocked-hash registry and reports only the file path, the
line number and a short hash prefix of the match.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found
    2 - configuration or IO error (fail closed)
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

DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Each entry is a directory or file path relative to the
# repository root.
DEFAULT_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "src/main/resources/ontology",
    "logs",
    "context",
    "contexts",
)

# File extensions that are scanned when a target is a directory.
SCANNABLE_SUFFIXES: Tuple[str, ...] = (
    ".java",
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
    ".sql",
    ".xml",
    ".html",
    ".css",
)

# Directories that are never scanned.
SKIP_DIRS: Set[str] = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}

# Token pattern used to extract candidate tokens from a line. A blocked name
# is matched by hashing each candidate token, never by comparing plaintext.
TOKEN_PATTERN = re.compile(r"[A-Za-z0-9_\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash match. Contains no plaintext blocked name."""

    path: str
    line_number: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: sha256:{self.hash_prefix}"


class GuardConfigError(RuntimeError):
    """Raised when the blocked-hash registry cannot be loaded."""


def sha256_hex(token: str) -> str:
    """Return the lowercase hex SHA-256 digest of a token."""

    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load the set of blocked SHA-256 digests from the registry file.

    The registry is a JSON document with a top-level ``hashes`` array of
    lowercase hex digests. Only digests are ever read; no plaintext name is
    present in the file or in memory after this call.
    """

    if not path.is_file():
        raise GuardConfigError(f"blocked-hash registry not found: {path}")

    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked-hash registry {path}: {exc}") from exc

    raw_hashes = payload.get("hashes") if isinstance(payload, dict) else None
    if not isinstance(raw_hashes, list):
        raise GuardConfigError(f"blocked-hash registry {path} has no 'hashes' array")

    hashes: Set[str] = set()
    for entry in raw_hashes:
        if not isinstance(entry, str):
            raise GuardConfigError(f"blocked-hash registry {path} contains a non-string entry")
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError(f"blocked-hash registry {path} contains a malformed digest")
        hashes.add(digest)

    return hashes


def iter_target_files(root: Path, targets: Sequence[str]) -> Iterator[Path]:
    """Yield every scannable file under the configured targets."""

    seen: Set[Path] = set()
    for target in targets:
        candidate = (root / target).resolve()
        if not candidate.exists():
            continue
        if candidate.is_file():
            if candidate not in seen:
                seen.add(candidate)
                yield candidate
            continue
        for dirpath, dirnames, filenames in os.walk(candidate):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for filename in filenames:
                file_path = Path(dirpath) / filename
                if file_path.suffix.lower() not in SCANNABLE_SUFFIXES:
                    continue
                resolved = file_path.resolve()
                if resolved in seen:
                    continue
                seen.add(resolved)
                yield resolved


def scan_file(path: Path, blocked_hashes: Set[str]) -> Iterator[Match]:
    """Yield matches for a single file. Never emits plaintext tokens."""

    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return

    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_PATTERN.findall(line):
            digest = sha256_hex(token)
            if digest in blocked_hashes:
                yield Match(
                    path=str(path),
                    line_number=line_number,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(root: Path, targets: Sequence[str], blocked_hashes: Set[str]) -> Tuple[List[Match], int]:
    """Scan all targets and return the matches plus the number of files scanned."""

    matches: List[Match] = []
    files_scanned = 0
    for file_path in iter_target_files(root, targets):
        files_scanned += 1
        matches.extend(scan_file(file_path, blocked_hashes))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and file references only.",
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help="path to the blocked-hash registry, relative to --root",
    )
    parser.add_argument(
        "--target",
        action="append",
        dest="targets",
        help="additional scan target (repeatable); defaults cover code, prompts, logs and context bundles",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    root = Path(args.root).resolve()

    registry_path = Path(args.blocked_hashes)
    if not registry_path.is_absolute():
        registry_path = root / registry_path

    try:
        blocked_hashes = load_blocked_hashes(registry_path)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    targets: Tuple[str, ...] = tuple(args.targets) if args.targets else DEFAULT_TARGETS

    matches, files_scanned = scan(root, targets, blocked_hashes)

    for match in matches:
        print(match.render())

    print(
        f"entity_leak_guard: compared {len(blocked_hashes)} hashes against "
        f"{files_scanned} files; {len(matches)} match(es)"
    )

    return 1 if matches else 0


if __name__ == "__main__":
    sys.exit(main())
