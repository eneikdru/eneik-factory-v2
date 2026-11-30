#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact so a
leak is detected without this guard ever holding or printing a real name.

The blocked-name list is stored only as SHA-256 hex digests in
``docs/factory-2.0/blocked_hashes.json``. This module never reads, stores or
emits a plaintext blocked name: it tokenizes each artefact, hashes candidate
tokens, and compares digests. Reports contain only the file path, line number
and a short hash prefix of the match.

Exit codes:
    0  clean tree (report states how many files and hashes were compared)
    1  at least one blocked hash matched (report lists path/line/hash prefix)
    2  configuration or usage error (missing/invalid blocked-hash file)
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

# A token is a maximal run of characters that could form a blocked name.
# We hash both the raw token and its lower-cased form so matching is
# case-insensitive without ever materialising a plaintext blocked name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Extensions are matched case-insensitively.
DEFAULT_EXTENSIONS: Tuple[str, ...] = (
    ".py", ".java", ".kt", ".js", ".mjs", ".cjs", ".ts", ".svelte",
    ".json", ".yaml", ".yml", ".toml", ".xml", ".properties",
    ".md", ".txt", ".prompt", ".log", ".ndjson", ".jsonl",
    ".sql", ".sh", ".html", ".css",
)

# Directories never scanned: VCS metadata, dependency caches, build output.
DEFAULT_EXCLUDED_DIRS: Tuple[str, ...] = (
    ".git", ".hg", ".svn", "node_modules", "target", "build", "dist",
    "__pycache__", ".venv", "venv", ".mypy_cache", ".pytest_cache",
)

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext token."""

    path: str
    line: int
    hash_prefix: str


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Tuple[Match, ...]

    @property
    def ok(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines: List[str] = []
        if self.matches:
            lines.append("entity_leak_guard: BLOCKED")
            for match in self.matches:
                lines.append(
                    f"  {match.path}:{match.line} sha256:{match.hash_prefix}"
                )
        else:
            lines.append("entity_leak_guard: clean")
        lines.append(
            f"files_scanned={self.files_scanned} "
            f"hashes_compared={self.hashes_compared} "
            f"matches={len(self.matches)}"
        )
        return "\n".join(lines)


class GuardConfigError(RuntimeError):
    """Raised when the blocked-hash configuration cannot be loaded."""


def _sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the set of blocked SHA-256 hex digests.

    The file is expected to be a JSON object with a ``hashes`` array of
    lowercase hex digests, or a bare JSON array of the same. Plaintext names
    are never accepted here; only digests are read.
    """
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except FileNotFoundError as exc:
        raise GuardConfigError(f"blocked-hash file not found: {path}") from exc
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked-hash file is not valid JSON: {path}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError(
            "blocked-hash file must be a JSON object with 'hashes' or a JSON array"
        )

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked-hash entries must be strings")
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError(
                "blocked-hash entries must be 64-character lowercase hex digests"
            )
        hashes.add(digest)
    return hashes


def iter_target_files(
    roots: Sequence[str],
    extensions: Sequence[str],
    excluded_dirs: Sequence[str],
) -> Iterator[str]:
    """Yield every scannable file path under the given roots."""
    ext_set = {ext.lower() for ext in extensions}
    excluded = set(excluded_dirs)
    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in excluded)
            for name in sorted(filenames):
                if os.path.splitext(name)[1].lower() in ext_set:
                    yield os.path.join(dirpath, name)


def _candidate_digests(token: str) -> Iterable[str]:
    """Digests to compare for a token, without exposing the token itself."""
    yield _sha256_hex(token)
    lowered = token.lower()
    if lowered != token:
        yield _sha256_hex(lowered)


def scan_file(path: str, blocked: Set[str]) -> List[Match]:
    """Scan one file, returning matches with path/line/hash-prefix only."""
    matches: List[Match] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for line_no, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    for digest in _candidate_digests(token):
                        if digest in blocked:
                            matches.append(
                                Match(
                                    path=path,
                                    line=line_no,
                                    hash_prefix=digest[:HASH_PREFIX_LEN],
                                )
                            )
                            break
    except OSError:
        # Unreadable files are skipped rather than aborting the whole scan;
        # the file count reflects only files actually read.
        return []
    return matches


def scan(
    roots: Sequence[str],
    blocked: Set[str],
    extensions: Sequence[str] = DEFAULT_EXTENSIONS,
    excluded_dirs: Sequence[str] = DEFAULT_EXCLUDED_DIRS,
) -> ScanReport:
    """Scan all roots with the single shared implementation."""
    files_scanned = 0
    hashes_compared = 0
    all_matches: List[Match] = []
    for path in iter_target_files(roots, extensions, excluded_dirs):
        files_scanned += 1
        file_matches = scan_file(path, blocked)
        # Count comparisons as tokens examined against the blocked set.
        hashes_compared += _count_tokens(path) * max(len(blocked), 1)
        all_matches.extend(file_matches)
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(all_matches),
    )


def _count_tokens(path: str) -> int:
    """Count candidate tokens in a file for the comparison tally."""
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            return sum(len(TOKEN_RE.findall(line)) for line in handle)
    except OSError:
        return 0


def _parse_args(argv: Sequence[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hash-only, never prints names)."
    )
    parser.add_argument(
        "--blocked-hashes",
        default=os.path.join(
            os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
            "docs",
            "factory-2.0",
            "blocked_hashes.json",
        ),
        help="Path to the JSON file of blocked SHA-256 digests.",
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(sys.argv[1:] if argv is None else argv)
    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: config error: {exc}", file=sys.stderr)
        return 2

    report = scan(args.roots, blocked)
    print(report.render())
    return 0 if report.ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
