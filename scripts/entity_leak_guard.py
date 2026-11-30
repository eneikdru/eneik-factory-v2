#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked entity names against every scanned
artefact surface (source code, prompts, logs, context bundles). The guard
never holds or prints a plaintext blocked name: the only persisted and
reported artefact is a hex digest (or a prefix of one).

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched
    2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_HASH_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_SURFACES = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "prompts",
    "logs",
    "context-bundles",
)
DEFAULT_EXCLUDES = (
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".eneik",
    "__pycache__",
)
HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Carries no plaintext name by construction."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


def sha256_hex(text: str) -> str:
    """Deterministic digest of a candidate token."""
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> Set[str]:
    """Load the set of blocked SHA-256 digests (lowercase hex).

    The registry file contains digests only; a plaintext name in it would be
    a leak in itself, so any non-hex entry is rejected.
    """
    if not registry_path.is_file():
        raise SystemExit(
            f"entity_leak_guard: hash registry not found: {registry_path}"
        )
    raw = json.loads(registry_path.read_text(encoding="utf-8"))
    entries = raw.get("blocked_hashes", raw) if isinstance(raw, dict) else raw
    if not isinstance(entries, list):
        raise SystemExit(
            "entity_leak_guard: hash registry must be a list or contain "
            "a 'blocked_hashes' list"
        )
    hashes: Set[str] = set()
    for entry in entries:
        value = entry.get("sha256") if isinstance(entry, dict) else entry
        if not isinstance(value, str):
            raise SystemExit(
                "entity_leak_guard: registry entry is not a string digest"
            )
        digest = value.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise SystemExit(
                "entity_leak_guard: registry contains a non-digest value; "
                "refusing to load plaintext into the guard"
            )
        hashes.add(digest)
    return hashes


def iter_files(
    roots: Sequence[Path], excludes: Sequence[str]
) -> Iterator[Path]:
    """Yield every regular file under the given roots, honouring excludes."""
    excluded = set(excludes)
    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in excluded]
            for name in filenames:
                yield Path(dirpath) / name


def candidate_tokens(line: str) -> Iterable[str]:
    """Yield the substrings of a line that could be a blocked name.

    A blocked name may appear as a whole line, as a whitespace-delimited
    token, or embedded in punctuation. We hash the stripped line and each
    whitespace-delimited token; this keeps the guard blind (it never needs
    to know what a name looks like) while still catching injected tokens.
    """
    stripped = line.strip()
    if stripped:
        yield stripped
    for token in stripped.replace("\t", " ").split(" "):
        token = token.strip("\"'`,;:()[]{}")
        if token:
            yield token


def scan_file(path: Path, blocked: Set[str]) -> List[Match]:
    """Return every blocked-hash match in a single file."""
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in candidate_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
                break
    return matches


def scan(
    roots: Sequence[Path],
    blocked: Set[str],
    excludes: Sequence[str],
) -> Tuple[List[Match], int]:
    """Scan all roots. Returns (matches, files_compared)."""
    matches: List[Match] = []
    files_compared = 0
    for path in iter_files(roots, excludes):
        files_compared += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard",
        description=(
            "Blind SHA-256 leak guard: compares blocked-name digests against "
            "scanned artefacts without ever holding a plaintext name."
        ),
    )
    parser.add_argument(
        "--registry",
        type=Path,
        default=DEFAULT_HASH_REGISTRY,
        help="JSON file containing blocked SHA-256 digests",
    )
    parser.add_argument(
        "--root",
        action="append",
        type=Path,
        default=None,
        help="Root to scan (repeatable); defaults to the standard surfaces",
    )
    parser.add_argument(
        "--exclude",
        action="append",
        default=None,
        help="Directory name to skip (repeatable)",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    blocked = load_blocked_hashes(args.registry)
    roots = [Path(r) for r in args.root] if args.root else [
        Path(r) for r in DEFAULT_SURFACES
    ]
    excludes = list(args.exclude) if args.exclude else list(DEFAULT_EXCLUDES)

    matches, files_compared = scan(roots, blocked, excludes)

    if matches:
        for match in matches:
            print(match.render())
        print(
            f"entity_leak_guard: FAIL - {len(matches)} blocked hash match(es) "
            f"across {files_compared} file(s) compared against "
            f"{len(blocked)} blocked hash(es)"
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_compared} file(s) compared against "
        f"{len(blocked)} blocked hash(es); no matches"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
