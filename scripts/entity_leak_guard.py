#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocked-name
list is loaded as hashes only, and all output is limited to file path, line
number and a short hash prefix.

Exit codes:
  0 - clean tree, no blocked hash found
  1 - at least one blocked hash found (blocking)
  2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_HASH_FILE = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces the single implementation must cover: code, prompts, logs and
# context bundles. Each entry is a directory or file path relative to the
# repository root.
DEFAULT_SCAN_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend",
    "prompts",
    "logs",
    "context",
    "context-bundles",
)

# Directories that never contain product artefacts worth scanning.
SKIP_DIR_NAMES = frozenset(
    {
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
)

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    path: str
    line_number: int
    hash_prefix: str


def _normalise_token(token: str) -> str:
    return token.strip()


def load_blocked_hashes(path: str) -> List[str]:
    """Load blocked SHA-256 hashes from a JSON file.

    Accepted shapes:
      - {"hashes": ["<hex>", ...]}
      - ["<hex>", ...]
      - {"blocked": [{"sha256": "<hex>"}, ...]}
    """
    with open(path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    raw: Iterable[object]
    if isinstance(payload, dict):
        if "hashes" in payload:
            raw = payload["hashes"]
        elif "blocked" in payload:
            raw = payload["blocked"]
        else:
            raise ValueError(
                "blocked hash file must contain 'hashes' or 'blocked'"
            )
    elif isinstance(payload, list):
        raw = payload
    else:
        raise ValueError("blocked hash file must be a JSON object or array")

    hashes: List[str] = []
    for item in raw:
        if isinstance(item, str):
            value = item
        elif isinstance(item, dict) and "sha256" in item:
            value = str(item["sha256"])
        else:
            raise ValueError("unsupported blocked hash entry")
        value = _normalise_token(value).lower()
        if len(value) != 64 or any(c not in "0123456789abcdef" for c in value):
            raise ValueError("blocked hash entry is not a SHA-256 hex digest")
        hashes.append(value)
    return hashes


def iter_files(targets: Sequence[str], root: str) -> Iterator[str]:
    for target in targets:
        absolute = target if os.path.isabs(target) else os.path.join(root, target)
        if os.path.isfile(absolute):
            yield absolute
            continue
        if not os.path.isdir(absolute):
            continue
        for dirpath, dirnames, filenames in os.walk(absolute):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                yield os.path.join(dirpath, name)


def _candidate_tokens(line: str) -> Iterator[str]:
    """Yield whitespace/punctuation-delimited tokens from a line."""
    token_chars: List[str] = []
    for char in line:
        if char.isalnum() or char in "_-.:@/\\":
            token_chars.append(char)
        else:
            if token_chars:
                yield "".join(token_chars)
                token_chars = []
    if token_chars:
        yield "".join(token_chars)


def scan_file(path: str, blocked: frozenset) -> List[Match]:
    matches: List[Match] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for line_number, line in enumerate(handle, start=1):
                for token in _candidate_tokens(line):
                    digest = hashlib.sha256(token.encode("utf-8")).hexdigest()
                    if digest in blocked:
                        matches.append(
                            Match(
                                path=path,
                                line_number=line_number,
                                hash_prefix=digest[:HASH_PREFIX_LEN],
                            )
                        )
    except OSError:
        return matches
    return matches


def run(targets: Sequence[str], hash_file: str, root: str) -> int:
    try:
        blocked_hashes = load_blocked_hashes(hash_file)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    blocked = frozenset(blocked_hashes)
    files_scanned = 0
    all_matches: List[Match] = []

    for path in iter_files(targets, root):
        files_scanned += 1
        all_matches.extend(scan_file(path, blocked))

    for match in all_matches:
        print(
            f"LEAK {match.path}:{match.line_number} sha256:{match.hash_prefix}"
        )

    print(
        f"entity_leak_guard: compared {len(blocked)} hashes against "
        f"{files_scanned} files; {len(all_matches)} match(es)"
    )

    return 1 if all_matches else 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hashes only, never plaintext)."
    )
    parser.add_argument(
        "--hash-file",
        default=DEFAULT_HASH_FILE,
        help="JSON file containing blocked SHA-256 hashes",
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="repository root used to resolve relative scan targets",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        help="files or directories to scan (defaults to all surfaces)",
    )
    args = parser.parse_args(argv)

    targets = args.targets if args.targets else list(DEFAULT_SCAN_TARGETS)
    return run(targets, args.hash_file, args.root)


if __name__ == "__main__":
    sys.exit(main())
