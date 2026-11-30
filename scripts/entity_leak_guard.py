#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every token found in the
scanned surfaces (code, prompts, logs, context bundles). The guard never holds
or prints a plaintext blocked name: the registry contains digests only, and the
report contains only file path, line number and a hash prefix.

Exit codes:
  0 - clean tree, no blocked hash matched
  1 - at least one blocked hash matched
  2 - usage / configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_REGISTRY = os.path.join("docs", "factory-2.0", "blocked_hashes.json")

# Surfaces covered by the single implementation. Each entry is a directory or
# file path; the same scanner walks all of them.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend",
    "logs",
    "context",
)

# File extensions treated as text artefacts. Binary files are skipped.
TEXT_EXTENSIONS: Set[str] = {
    ".java", ".py", ".js", ".ts", ".svelte", ".json", ".yaml", ".yml",
    ".md", ".txt", ".log", ".properties", ".xml", ".html", ".css", ".sql",
    ".sh", ".cfg", ".ini", ".toml", ".env", "",
}

# Directories never scanned: VCS metadata and dependency trees.
SKIP_DIRS: Set[str] = {".git", "node_modules", "target", "build", "dist", "__pycache__"}

# A token is a run of word characters, dots, dashes or underscores.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


def normalize(name: str) -> str:
    return name.strip().lower()


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: str) -> Set[str]:
    if not os.path.isfile(registry_path):
        raise SystemExit(f"entity_leak_guard: registry not found: {registry_path}")
    with open(registry_path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)
    raw = payload.get("hashes")
    if not isinstance(raw, list):
        raise SystemExit("entity_leak_guard: registry 'hashes' must be a list")
    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str) or len(entry) != 64:
            raise SystemExit("entity_leak_guard: registry entries must be 64-char hex digests")
        hashes.add(entry.lower())
    return hashes


def iter_files(surfaces: Sequence[str]) -> Iterator[str]:
    for surface in surfaces:
        if os.path.isfile(surface):
            yield surface
            continue
        if not os.path.isdir(surface):
            continue
        for root, dirs, files in os.walk(surface):
            dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
            for name in files:
                ext = os.path.splitext(name)[1].lower()
                if ext in TEXT_EXTENSIONS:
                    yield os.path.join(root, name)


def scan_file(path: str, blocked: Set[str]) -> Iterator[Match]:
    try:
        with open(path, "r", encoding="utf-8", errors="ignore") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = sha256_hex(normalize(token))
                    if digest in blocked:
                        yield Match(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
    except OSError:
        return


def scan(surfaces: Sequence[str], blocked: Set[str]) -> Tuple[List[Match], int]:
    matches: List[Match] = []
    files_scanned = 0
    for path in iter_files(surfaces):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument("--registry", default=DEFAULT_REGISTRY, help="blocked hash registry (JSON)")
    parser.add_argument("--surface", action="append", dest="surfaces",
                        help="path to scan; may be repeated (default: standard surfaces)")
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    blocked = load_blocked_hashes(args.registry)
    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    matches, files_scanned = scan(surfaces, blocked)

    for match in matches:
        print(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")

    if matches:
        print(f"entity_leak_guard: FAILED - {len(matches)} match(es) across "
              f"{files_scanned} file(s), {len(blocked)} hash(es) compared")
        return 1

    print(f"entity_leak_guard: OK - {files_scanned} file(s) scanned, "
          f"{len(blocked)} hash(es) compared, 0 matches")
    return 0


if __name__ == "__main__":
    sys.exit(main())
