#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: blocked names are
loaded only as digests, and matches are reported as path, line number and a
short hash prefix.

Exit codes:
    0 - clean tree, no blocked digest found
    1 - at least one blocked digest found (blocking)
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
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12

# Token boundary: a candidate token is a maximal run of word characters,
# hyphens and dots. This keeps identifiers, slugs and file stems intact.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-]+")

# Surfaces covered by the single implementation. Each entry is a directory
# or file path relative to the scan root; the same scanner walks all of them.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
    "contexts",
    "context-bundles",
)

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

MAX_FILE_BYTES = 4 * 1024 * 1024


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load blocked digests from a JSON file.

    Accepted shapes:
        ["<hex digest>", ...]
        {"blocked_hashes": ["<hex digest>", ...]}

    Plaintext names are never accepted here; only digests.
    """
    with open(path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    if isinstance(payload, dict):
        raw = payload.get("blocked_hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise ValueError("blocked hash file must be a JSON list or object")

    digests: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("blocked hash entries must be strings")
        digest = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise ValueError("blocked hash entries must be 64-char hex digests")
        digests.add(digest)
    return digests


def iter_files(root: str, surfaces: Sequence[str], excluded_dirs: Sequence[str]) -> Iterator[str]:
    excluded = set(excluded_dirs)
    for surface in surfaces:
        target = os.path.join(root, surface)
        if not os.path.exists(target):
            continue
        if os.path.isfile(target):
            yield target
            continue
        for dirpath, dirnames, filenames in os.walk(target):
            dirnames[:] = sorted(d for d in dirnames if d not in excluded)
            for name in sorted(filenames):
                yield os.path.join(dirpath, name)


def read_text(path: str) -> str | None:
    try:
        if os.path.getsize(path) > MAX_FILE_BYTES:
            return None
        with open(path, "r", encoding="utf-8", errors="strict") as handle:
            return handle.read()
    except (OSError, UnicodeDecodeError):
        return None


def scan_text(path: str, text: str, blocked: Set[str]) -> List[Match]:
    matches: List[Match] = []
    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(Match(path=path, line=line_no, hash_prefix=digest[:HASH_PREFIX_LEN]))
    return matches


def scan(root: str, blocked: Set[str], surfaces: Sequence[str], excluded_dirs: Sequence[str]) -> Tuple[List[Match], int, int]:
    matches: List[Match] = []
    files_scanned = 0
    for path in iter_files(root, surfaces, excluded_dirs):
        text = read_text(path)
        if text is None:
            continue
        files_scanned += 1
        matches.extend(scan_text(os.path.relpath(path, root), text, blocked))
    return matches, files_scanned, len(blocked)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument("--root", default=".", help="scan root (default: .)")
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        help="JSON file containing blocked SHA-256 digests",
    )
    parser.add_argument(
        "--surface",
        action="append",
        default=None,
        help="surface to scan (repeatable); defaults to the built-in surface list",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        default=None,
        help="directory name to skip (repeatable)",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)

    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surface) if args.surface else DEFAULT_SURFACES
    excluded = tuple(args.exclude_dir) if args.exclude_dir else DEFAULT_EXCLUDED_DIRS

    matches, files_scanned, hashes_compared = scan(args.root, blocked, surfaces, excluded)

    for match in matches:
        print(match.render())

    if matches:
        print(
            f"entity_leak_guard: FAIL {len(matches)} match(es) across "
            f"{files_scanned} file(s); {hashes_compared} blocked hash(es) compared",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK {files_scanned} file(s) scanned; "
        f"{hashes_compared} blocked hash(es) compared"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
