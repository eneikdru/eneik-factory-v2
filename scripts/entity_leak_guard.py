#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: blocked names are
hashed at load time and only digests are kept in memory and in the report.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (blocking)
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
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces covered by the single implementation: source code, prompts,
# logs and context bundles. One walker, one matcher, no per-surface copy.
DEFAULT_INCLUDE_SUFFIXES: Tuple[str, ...] = (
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
    ".sql",
    ".xml",
    ".html",
    ".css",
)

DEFAULT_EXCLUDE_DIRS: Tuple[str, ...] = (
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
)

# Token boundary: a blocked name is matched as a whole token, not as a
# substring of a longer identifier.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]*")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


class GuardConfigError(Exception):
    """Raised when the blocked-hash configuration cannot be loaded."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load blocked-name digests.

    Accepts either a JSON list of hex digests or a JSON object with a
    ``hashes`` list. Plaintext names are never accepted here: the file is
    expected to already contain digests only.
    """
    if not path.is_file():
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError(f"unsupported blocked hash format in {path}")

    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigError(f"non-string blocked hash entry in {path}")
        digest = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise GuardConfigError(
                f"blocked hash entry is not a SHA-256 hex digest in {path}"
            )
        hashes.add(digest)
    return hashes


def iter_files(
    roots: Sequence[Path],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[Path]:
    excluded = set(exclude_dirs)
    suffixes = tuple(s.lower() for s in include_suffixes)
    for root in roots:
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in excluded]
            for name in filenames:
                candidate = Path(dirpath) / name
                if suffixes and candidate.suffix.lower() not in suffixes:
                    continue
                yield candidate


def scan_file(path: Path, blocked: Set[str]) -> List[Match]:
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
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


def scan(
    roots: Sequence[Path],
    blocked: Set[str],
    include_suffixes: Sequence[str] = DEFAULT_INCLUDE_SUFFIXES,
    exclude_dirs: Sequence[str] = DEFAULT_EXCLUDE_DIRS,
) -> Tuple[List[Match], int]:
    matches: List[Match] = []
    files_scanned = 0
    for path in iter_files(roots, include_suffixes, exclude_dirs):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_scanned


def format_report(matches: Iterable[Match], files_scanned: int, hashes: int) -> str:
    lines = [
        f"entity_leak_guard: compared {hashes} blocked hashes against "
        f"{files_scanned} files"
    ]
    for match in matches:
        lines.append(
            f"LEAK {match.path}:{match.line} sha256:{match.hash_prefix}"
        )
    if matches:
        lines.append(f"entity_leak_guard: {len(list(matches))} match(es) found")
    else:
        lines.append("entity_leak_guard: clean")
    return "\n".join(lines)


def parse_args(argv: Sequence[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard for blocked entity names."
    )
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help="JSON file containing SHA-256 digests of blocked names",
    )
    parser.add_argument(
        "--root",
        action="append",
        default=None,
        help="root path to scan (repeatable, defaults to repository root)",
    )
    parser.add_argument(
        "--include-suffix",
        action="append",
        default=None,
        help="file suffix to include (repeatable)",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    try:
        blocked = load_blocked_hashes(Path(args.blocked_hashes))
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    roots = [Path(p) for p in args.root] if args.root else [Path(".")]
    suffixes = (
        tuple(args.include_suffix) if args.include_suffix else DEFAULT_INCLUDE_SUFFIXES
    )

    matches, files_scanned = scan(roots, blocked, include_suffixes=suffixes)
    print(format_report(matches, files_scanned, len(blocked)))
    return 1 if matches else 0


if __name__ == "__main__":
    raise SystemExit(main())
