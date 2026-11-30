#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked entity names against every scanned
artefact (source code, prompts, logs, context bundles). The guard never
holds or prints a plaintext blocked name: it loads only digests from a
hash manifest and emits only file path, line number and hash prefix on a
match.

Exit codes:
  0 - clean tree, no blocked hash found
  1 - at least one blocked hash found (leak)
  2 - configuration / usage error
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

# Token pattern: contiguous runs of word characters, hyphens and dots.
# This is intentionally broad so that names embedded in prompts, log lines
# and context bundles are still tokenised the same way as in source code.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-]{3,}")

# Directories that are never scanned (build output, VCS metadata, deps).
DEFAULT_EXCLUDED_DIRS: Tuple[str, ...] = (
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
)

# File suffixes treated as text. Binary artefacts are skipped.
DEFAULT_INCLUDED_SUFFIXES: Tuple[str, ...] = (
    ".java",
    ".kt",
    ".py",
    ".js",
    ".ts",
    ".svelte",
    ".json",
    ".yaml",
    ".yml",
    ".xml",
    ".properties",
    ".md",
    ".txt",
    ".log",
    ".html",
    ".css",
    ".sh",
    ".sql",
)

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(manifest_path: Path) -> Set[str]:
    """Load blocked SHA-256 digests from a JSON manifest.

    Accepted manifest shapes:
      {"blocked_hashes": ["<hex>", ...]}
      ["<hex>", ...]
    """
    raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        values = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        values = raw
    else:
        raise ValueError("manifest must be a JSON object or array")
    hashes: Set[str] = set()
    for value in values:
        if not isinstance(value, str) or len(value) != 64:
            raise ValueError("manifest entries must be 64-char hex digests")
        hashes.add(value.lower())
    return hashes


def iter_files(
    roots: Sequence[Path],
    excluded_dirs: Iterable[str] = DEFAULT_EXCLUDED_DIRS,
    included_suffixes: Iterable[str] = DEFAULT_INCLUDED_SUFFIXES,
) -> Iterator[Path]:
    excluded = set(excluded_dirs)
    suffixes = set(included_suffixes)
    for root in roots:
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in excluded]
            for name in filenames:
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in suffixes:
                    yield candidate


def scan_file(path: Path, blocked: Set[str]) -> List[Match]:
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return matches
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return matches


def run(
    roots: Sequence[Path],
    manifest_path: Path,
    excluded_dirs: Iterable[str] = DEFAULT_EXCLUDED_DIRS,
    included_suffixes: Iterable[str] = DEFAULT_INCLUDED_SUFFIXES,
) -> Tuple[int, List[Match], int, int]:
    """Return (exit_code, matches, files_scanned, hashes_compared)."""
    blocked = load_blocked_hashes(manifest_path)
    files_scanned = 0
    hashes_compared = 0
    all_matches: List[Match] = []
    for path in iter_files(roots, excluded_dirs, included_suffixes):
        files_scanned += 1
        try:
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        for lineno, line in enumerate(text.splitlines(), start=1):
            for token in TOKEN_RE.findall(line):
                hashes_compared += 1
                digest = sha256_hex(token)
                if digest in blocked:
                    all_matches.append(
                        Match(
                            path=str(path),
                            line=lineno,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
                    )
    exit_code = 1 if all_matches else 0
    return exit_code, all_matches, files_scanned, hashes_compared


def format_report(
    matches: Sequence[Match], files_scanned: int, hashes_compared: int
) -> str:
    lines: List[str] = []
    for match in matches:
        lines.append(
            f"LEAK {match.path}:{match.line} hash_prefix={match.hash_prefix}"
        )
    if matches:
        lines.append(
            f"FAIL: {len(matches)} blocked hash match(es) across "
            f"{files_scanned} file(s); {hashes_compared} hash(es) compared"
        )
    else:
        lines.append(
            f"OK: 0 blocked hash matches across {files_scanned} file(s); "
            f"{hashes_compared} hash(es) compared"
        )
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hashes only, never plaintext)."
    )
    parser.add_argument(
        "--manifest",
        required=True,
        type=Path,
        help="JSON file with blocked SHA-256 digests",
    )
    parser.add_argument(
        "--root",
        action="append",
        default=None,
        type=Path,
        help="Root path to scan (repeatable; defaults to repo root)",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        default=None,
        help="Directory name to exclude (repeatable)",
    )
    parser.add_argument(
        "--suffix",
        action="append",
        default=None,
        help="File suffix to include (repeatable)",
    )
    args = parser.parse_args(argv)

    roots = args.root or [Path(".")]
    excluded = args.exclude_dir or DEFAULT_EXCLUDED_DIRS
    suffixes = args.suffix or DEFAULT_INCLUDED_SUFFIXES

    try:
        exit_code, matches, files_scanned, hashes_compared = run(
            roots, args.manifest, excluded, suffixes
        )
    except (OSError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    print(format_report(matches, files_scanned, hashes_compared))
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
