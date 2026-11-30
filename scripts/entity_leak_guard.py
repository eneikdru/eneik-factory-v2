#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against digests of candidate tokens
extracted from every scanned artefact. The guard never holds or prints a
plaintext blocked name: blocked names are read once, hashed, and the plaintext
is discarded before any scanning or reporting happens.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (leak detected)
    2 - configuration or input error

Report format (stdout), one line per match:
    LEAK <file-path>:<line-number> sha256:<hash-prefix>

Summary line (stdout), always printed on a successful scan:
    scanned <N> files, compared <M> hashes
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

# Candidate token pattern: identifiers, dotted names, hyphenated names.
# Deliberately broad so that a blocked name embedded in prose, code, a log
# line or a context bundle is still extracted as a candidate token.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "src/main/resources",
)

SKIP_DIR_NAMES: Set[str] = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}

SKIP_FILE_SUFFIXES: Tuple[str, ...] = (
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".jar",
    ".class",
    ".woff",
    ".woff2",
)

MAX_FILE_BYTES = 2 * 1024 * 1024


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load blocked names from JSON and return only their SHA-256 digests.

    Accepted shapes:
        ["name", ...]
        {"blocked": ["name", ...]}
        {"blocked_hashes": ["<hex>", ...]}
    Plaintext names are hashed and immediately dropped; only digests are kept.
    """
    with open(path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    digests: Set[str] = set()

    if isinstance(payload, list):
        names: Sequence[str] = payload
        for name in names:
            if isinstance(name, str) and name:
                digests.add(sha256_hex(name))
        return digests

    if isinstance(payload, dict):
        names = payload.get("blocked", []) or []
        for name in names:
            if isinstance(name, str) and name:
                digests.add(sha256_hex(name))
        precomputed = payload.get("blocked_hashes", []) or []
        for digest in precomputed:
            if isinstance(digest, str) and len(digest) == 64:
                digests.add(digest.lower())
        return digests

    raise ValueError("blocked hashes file must be a JSON list or object")


def iter_files(roots: Iterable[str]) -> Iterator[str]:
    for root in roots:
        if not os.path.exists(root):
            continue
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for filename in filenames:
                if filename.endswith(SKIP_FILE_SUFFIXES):
                    continue
                yield os.path.join(dirpath, filename)


def read_text(path: str) -> str | None:
    try:
        if os.path.getsize(path) > MAX_FILE_BYTES:
            return None
        with open(path, "r", encoding="utf-8", errors="ignore") as handle:
            return handle.read()
    except OSError:
        return None


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


def scan_file(path: str, blocked: Set[str]) -> List[Match]:
    text = read_text(path)
    if text is None:
        return []

    matches: List[Match] = []
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=path,
                        line=line_number,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return matches


def run(blocked_path: str, roots: Sequence[str]) -> int:
    try:
        blocked = load_blocked_hashes(blocked_path)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"error: cannot load blocked hashes: {exc}", file=sys.stderr)
        return 2

    if not blocked:
        print("error: blocked hash set is empty", file=sys.stderr)
        return 2

    files_scanned = 0
    hashes_compared = 0
    all_matches: List[Match] = []

    for path in iter_files(roots):
        files_scanned += 1
        file_matches = scan_file(path, blocked)
        hashes_compared += 1
        all_matches.extend(file_matches)

    for match in all_matches:
        print(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")

    print(f"scanned {files_scanned} files, compared {hashes_compared} hashes")

    return 1 if all_matches else 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "--blocked",
        default="docs/factory-2.0/blocked_hashes.json",
        help="path to the blocked names/hashes JSON file",
    )
    parser.add_argument(
        "--root",
        action="append",
        default=None,
        help="root path to scan (repeatable); defaults to the standard surfaces",
    )
    args = parser.parse_args(argv)

    roots = args.root if args.root else list(DEFAULT_SURFACES)
    return run(args.blocked, roots)


if __name__ == "__main__":
    sys.exit(main())
