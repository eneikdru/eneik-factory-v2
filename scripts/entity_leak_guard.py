#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: blocked names are
loaded, hashed, and immediately discarded; only hash prefixes appear in any
output surface (stdout, stderr, logs).

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (hard blocking gate)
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

# Surfaces covered by the single implementation. Each entry is a directory or
# file path relative to the repository root. Code, prompts, logs and context
# bundles are all scanned by the same code path below.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend",
    "logs",
    "context",
    "contexts",
    "prompts",
)

DEFAULT_BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json"

# Binary-ish extensions are skipped: hashing their bytes would produce noise
# without ever matching a name hash.
SKIP_SUFFIXES = frozenset(
    {
        ".png",
        ".jpg",
        ".jpeg",
        ".gif",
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

SKIP_DIR_NAMES = frozenset(
    {
        ".git",
        "node_modules",
        "target",
        "build",
        "dist",
        ".venv",
        "__pycache__",
    }
)


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> set[str]:
    """Load blocked hashes from a JSON file.

    Accepted shapes:
        ["<hex>", ...]
        {"hashes": ["<hex>", ...]}
        {"blocked_hashes": ["<hex>", ...]}

    Plaintext names are never accepted here; only pre-computed hashes.
    """
    if not path.is_file():
        raise FileNotFoundError(f"blocked hashes file not found: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        for key in ("hashes", "blocked_hashes"):
            if key in raw:
                raw = raw[key]
                break
        else:
            raise ValueError(
                f"blocked hashes file {path} must contain a 'hashes' or "
                f"'blocked_hashes' list"
            )
    if not isinstance(raw, list):
        raise ValueError(f"blocked hashes file {path} must contain a list")
    hashes: set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError(f"blocked hash entry must be a string: {entry!r}")
        hashes.add(entry.strip().lower())
    return hashes


def iter_files(surfaces: Sequence[str], root: Path) -> Iterator[Path]:
    for surface in surfaces:
        base = root / surface
        if base.is_file():
            yield base
            continue
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def iter_tokens(line: str) -> Iterator[str]:
    """Yield candidate tokens from a line.

    A blocked name may appear as a whole line, a whitespace-delimited word, or
    a quoted/JSON string. We hash each candidate and compare against the
    blocked hash set; the plaintext never leaves this function.
    """
    stripped = line.strip()
    if stripped:
        yield stripped
    for token in stripped.replace('"', " ").replace("'", " ").split():
        if token:
            yield token


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


def scan(
    surfaces: Sequence[str],
    blocked_hashes: set[str],
    root: Path,
) -> tuple[list[Match], int, int]:
    """Scan surfaces and return (matches, files_scanned, hashes_compared)."""
    matches: list[Match] = []
    files_scanned = 0
    hashes_compared = 0
    for file_path in iter_files(surfaces, root):
        try:
            text = file_path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        files_scanned += 1
        rel = str(file_path.relative_to(root))
        for lineno, line in enumerate(text.splitlines(), start=1):
            for token in iter_tokens(line):
                digest = sha256_hex(token)
                hashes_compared += 1
                if digest in blocked_hashes:
                    matches.append(
                        Match(
                            path=rel,
                            line=lineno,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
                    )
    return matches, files_scanned, hashes_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hash-only reporting)."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="Repository root to scan (default: current directory).",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help=f"Path to blocked hashes JSON (default: {DEFAULT_BLOCKED_HASHES}).",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="Surface to scan; may be repeated. Defaults to the built-in list.",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(list(argv) if argv is not None else None)
    root = Path(args.root).resolve()
    blocked_path = Path(args.blocked_hashes)
    if not blocked_path.is_absolute():
        blocked_path = root / blocked_path
    try:
        blocked_hashes = load_blocked_hashes(blocked_path)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2
    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    matches, files_scanned, hashes_compared = scan(surfaces, blocked_hashes, root)
    if matches:
        for match in matches:
            print(match.render())
        print(
            f"entity_leak_guard: FAILED - {len(matches)} blocked hash match(es) "
            f"across {files_scanned} file(s), {hashes_compared} hash(es) compared",
            file=sys.stderr,
        )
        return 1
    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) scanned, "
        f"{hashes_compared} hash(es) compared against {len(blocked_hashes)} "
        f"blocked hash(es)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
