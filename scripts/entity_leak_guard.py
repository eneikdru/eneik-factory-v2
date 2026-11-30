#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 digests of blocked entity names against SHA-256 digests of
candidate tokens extracted from every scanned artefact (source code, prompts,
logs, context bundles). The guard never holds, prints or logs a plaintext
blocked name: only file paths, line numbers and hash prefixes are emitted.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched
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

DEFAULT_BLOCKED_HASHES = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces covered by the single scanner implementation. Each entry is a
# (glob-ish suffix set, description) pair; the scanner walks the tree once and
# classifies every file, so no surface gets its own copy of the logic.
SCAN_SURFACES: Tuple[str, ...] = (
    ".java",
    ".kt",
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
    ".xml",
    ".sql",
    ".html",
    ".css",
)

# Directories that never contain product artefacts worth scanning.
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

# A candidate token is a maximal run of identifier-ish characters. Blocked
# names are compared as whole tokens so that a substring of a longer word does
# not produce a false positive.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Carries no plaintext name by construction."""

    path: str
    line: int
    hash_prefix: str


class GuardConfigError(RuntimeError):
    """Raised when the blocked-hash catalogue cannot be loaded."""


def _sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the set of blocked SHA-256 digests.

    Accepts either a JSON list of hex digests or an object with a
    ``blocked_hashes`` key holding that list. Plaintext names are never
    accepted here: the catalogue is hash-only by contract.
    """
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except OSError as exc:
        raise GuardConfigError(f"cannot read blocked hash catalogue: {path}") from exc
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked hash catalogue is not valid JSON: {path}") from exc

    if isinstance(payload, dict):
        raw = payload.get("blocked_hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError("blocked hash catalogue must be a list or an object")

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash entries must be strings")
        normalised = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", normalised):
            raise GuardConfigError("blocked hash entries must be 64-char hex digests")
        hashes.add(normalised)
    return hashes


def iter_candidate_files(root: str) -> Iterator[str]:
    """Yield every scannable file under ``root`` exactly once."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for filename in sorted(filenames):
            if not filename.endswith(SCAN_SURFACES):
                continue
            yield os.path.join(dirpath, filename)


def scan_file(path: str, blocked: Set[str]) -> List[Match]:
    """Scan one file, returning matches without ever surfacing plaintext."""
    matches: List[Match] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = _sha256_hex(token)
                    if digest in blocked:
                        matches.append(
                            Match(
                                path=path,
                                line=lineno,
                                hash_prefix=digest[:HASH_PREFIX_LEN],
                            )
                        )
    except OSError:
        # An unreadable file is not a leak; skip it rather than abort the scan.
        return matches
    return matches


def scan_tree(root: str, blocked: Set[str]) -> Tuple[List[Match], int, int]:
    """Scan the whole tree once. Returns (matches, files_scanned, hashes_compared)."""
    all_matches: List[Match] = []
    files_scanned = 0
    hashes_compared = 0
    for path in iter_candidate_files(root):
        files_scanned += 1
        file_matches = scan_file(path, blocked)
        all_matches.extend(file_matches)
        # Every token in the file was hashed and compared; count them so the
        # clean-tree report can state how much work was actually done.
        hashes_compared += _count_tokens(path)
    return all_matches, files_scanned, hashes_compared


def _count_tokens(path: str) -> int:
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            return sum(len(TOKEN_RE.findall(line)) for line in handle)
    except OSError:
        return 0


def format_report(matches: Sequence[Match], files_scanned: int, hashes_compared: int) -> str:
    """Render a report containing hashes and file references only."""
    lines: List[str] = []
    for match in matches:
        lines.append(f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}")
    if matches:
        lines.append(
            f"FAIL: {len(matches)} blocked hash match(es) across {files_scanned} file(s); "
            f"{hashes_compared} hash(es) compared"
        )
    else:
        lines.append(
            f"OK: no blocked hash matched; {files_scanned} file(s) scanned, "
            f"{hashes_compared} hash(es) compared"
        )
    return "\n".join(lines)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (hash-only, never prints names)"
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="Root directory to scan (default: current working directory)",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help="Path to the blocked SHA-256 hash catalogue",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except GuardConfigError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    matches, files_scanned, hashes_compared = scan_tree(args.root, blocked)
    print(format_report(matches, files_scanned, hashes_compared))
    return 1 if matches else 0


if __name__ == "__main__":
    sys.exit(main())
