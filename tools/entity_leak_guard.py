#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds or prints a plaintext blocked name: the
blocklist file stores only hashes, and every report line contains only a
file path, a line number and a hash prefix.

Surfaces covered by the single scan() implementation:
  - source code
  - prompts
  - logs
  - context bundles

Exit codes:
  0  clean tree, nothing matched
  1  at least one blocked hash matched
  2  configuration / usage error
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
from typing import Iterable, Iterator, Sequence

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKLIST = Path(__file__).resolve().parent / "entity_leak_blocklist.json"

# Surfaces the guard must cover. Each entry is (name, list of glob patterns).
# All of them are fed through the same scan() function below.
SURFACES: tuple[tuple[str, tuple[str, ...]], ...] = (
    (
        "code",
        (
            "**/*.py",
            "**/*.java",
            "**/*.js",
            "**/*.ts",
            "**/*.svelte",
            "**/*.sql",
            "**/*.yaml",
            "**/*.yml",
            "**/*.json",
            "**/*.xml",
            "**/*.properties",
            "**/*.md",
        ),
    ),
    (
        "prompts",
        (
            "**/prompts/**/*.txt",
            "**/prompts/**/*.md",
            "**/prompts/**/*.json",
            "**/*.prompt",
        ),
    ),
    (
        "logs",
        (
            "**/*.log",
            "**/logs/**/*.txt",
            "**/logs/**/*.jsonl",
        ),
    ),
    (
        "context",
        (
            "**/context/**/*.json",
            "**/context/**/*.md",
            "**/context/**/*.txt",
            "**/*.context.json",
        ),
    ),
)

# Directories that are never scanned: VCS metadata, dependency caches and
# build output. Kept as a plain tuple so the guard has no hidden config.
SKIP_DIRS = frozenset(
    {
        ".git",
        ".hg",
        ".svn",
        "node_modules",
        "target",
        "build",
        "dist",
        "__pycache__",
        ".venv",
        "venv",
        ".mypy_cache",
        ".pytest_cache",
    }
)

# A token is a maximal run of characters that could plausibly be part of an
# entity name. We hash every token and every adjacent token pair so that
# multi-word names are caught without ever materialising the name itself.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]*")


@dataclass(frozen=True)
class Match:
    """A single leak finding. Contains no plaintext blocked name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines = [
            f"files scanned: {self.files_scanned}",
            f"hashes compared: {self.hashes_compared}",
            f"matches: {len(self.matches)}",
        ]
        for match in self.matches:
            lines.append(match.render())
        return "\n".join(lines)


class BlocklistError(RuntimeError):
    """Raised when the blocklist file is missing or malformed."""


def _normalise_hash(value: str) -> str:
    """Return a lowercase hex SHA-256 digest, rejecting anything else."""

    candidate = value.strip().lower()
    if candidate.startswith("sha256:"):
        candidate = candidate[len("sha256:") :]
    if not re.fullmatch(r"[0-9a-f]{64}", candidate):
        raise BlocklistError("blocklist entry is not a 64-char hex SHA-256 digest")
    return candidate


def load_blocklist(path: Path) -> frozenset[str]:
    """Load the set of blocked SHA-256 digests.

    The file may be either a JSON list of hex digests or a JSON object with a
    ``hashes`` key. Plaintext names are never accepted here: an entry that is
    not a valid digest is a hard configuration error.
    """

    if not path.is_file():
        raise BlocklistError(f"blocklist not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise BlocklistError(f"blocklist is not valid JSON: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise BlocklistError("blocklist must be a JSON list or an object with a 'hashes' key")

    if not isinstance(entries, list):
        raise BlocklistError("blocklist 'hashes' must be a list")

    return frozenset(_normalise_hash(str(entry)) for entry in entries)


def _iter_files(root: Path, patterns: Sequence[str]) -> Iterator[Path]:
    """Yield files under ``root`` matching ``patterns``, skipping SKIP_DIRS."""

    seen: set[Path] = set()
    for pattern in patterns:
        for candidate in root.glob(pattern):
            if not candidate.is_file():
                continue
            if any(part in SKIP_DIRS for part in candidate.parts):
                continue
            resolved = candidate.resolve()
            if resolved in seen:
                continue
            seen.add(resolved)
            yield candidate


def _candidate_tokens(line: str) -> Iterator[str]:
    """Yield single tokens and adjacent token pairs from one line."""

    tokens = TOKEN_RE.findall(line)
    for token in tokens:
        yield token
    for left, right in zip(tokens, tokens[1:]):
        yield f"{left} {right}"


def _hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def scan_file(path: Path, blocked: frozenset[str]) -> tuple[int, list[Match]]:
    """Scan one file. Returns (hashes_compared, matches)."""

    compared = 0
    matches: list[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return 0, matches

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in _candidate_tokens(line):
            digest = _hash_token(token)
            compared += 1
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return compared, matches


def scan(root: Path, blocked: frozenset[str], surfaces: Iterable[tuple[str, Sequence[str]]] = SURFACES) -> ScanReport:
    """Scan every configured surface under ``root`` with one implementation."""

    files_scanned = 0
    hashes_compared = 0
    matches: list[Match] = []

    for _surface_name, patterns in surfaces:
        for path in _iter_files(root, patterns):
            files_scanned += 1
            compared, found = scan_file(path, blocked)
            hashes_compared += compared
            matches.extend(found)

    matches.sort(key=lambda m: (m.path, m.line, m.hash_prefix))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard. Reports hashes only.",
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.cwd(),
        help="root directory to scan (default: current working directory)",
    )
    parser.add_argument(
        "--blocklist",
        type=Path,
        default=DEFAULT_BLOCKLIST,
        help="JSON file of blocked SHA-256 digests",
    )
    parser.add_argument(
        "--self-audit",
        action="store_true",
        help="also scan this guard's own source and assert no plaintext names leak",
    )
    return parser


def _self_audit(blocked: frozenset[str]) -> list[Match]:
    """Scan the guard's own source with the same scan_file implementation."""

    own_source = Path(__file__).resolve()
    _compared, matches = scan_file(own_source, blocked)
    return matches


def main(argv: Sequence[str] | None = None) -> int:
    parser = _build_parser()
    args = parser.parse_args(argv)

    try:
        blocked = load_blocklist(args.blocklist)
    except BlocklistError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    root = args.root.resolve()
    if not root.is_dir():
        print(f"entity_leak_guard: root is not a directory: {root}", file=sys.stderr)
        return 2

    report = scan(root, blocked)

    if args.self_audit:
        self_matches = _self_audit(blocked)
        if self_matches:
            report = ScanReport(
                files_scanned=report.files_scanned + 1,
                hashes_compared=report.hashes_compared,
                matches=tuple(sorted(report.matches + tuple(self_matches), key=lambda m: (m.path, m.line, m.hash_prefix))),
            )

    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
