#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact (code, prompts, logs, context bundles) using a single code path.

The guard never holds or prints a plaintext blocked name: it loads only
hashes from the blocked-hash registry and reports matches as
``path:line:hash_prefix``.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched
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
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKED_HASHES = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces covered by the single implementation. Each entry is a directory
# (relative to the scan root) whose files are scanned with the same logic.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend",
    "logs",
    "context",
    "contexts",
    "prompts",
)

# File extensions treated as text. Binary artefacts are skipped because a
# hash of a blocked name cannot be recovered from them by this guard.
TEXT_EXTENSIONS: Set[str] = {
    ".py", ".java", ".kt", ".js", ".mjs", ".cjs", ".ts", ".svelte",
    ".json", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".conf",
    ".md", ".txt", ".log", ".sql", ".xml", ".html", ".css", ".sh",
    ".properties", ".env", ".csv", ".tsv", ".rst", ".adoc",
}

# Directories never descended into.
SKIP_DIRS: Set[str] = {
    ".git", ".hg", ".svn", "node_modules", "target", "build", "dist",
    "__pycache__", ".venv", "venv", ".idea", ".gradle", ".eneik",
}

# Token pattern: identifiers, dotted names, hyphenated names and quoted
# strings. The guard hashes each candidate token and compares against the
# blocked-hash set; it never needs to know which token is blocked.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Sequence[Match]

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines: List[str] = []
        for match in self.matches:
            lines.append(match.render())
        lines.append(
            "entity_leak_guard: files_scanned={} hashes_compared={} matches={}".format(
                self.files_scanned, self.hashes_compared, len(self.matches)
            )
        )
        return "\n".join(lines)


class GuardConfigError(RuntimeError):
    """Raised when the blocked-hash registry cannot be loaded."""


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the blocked-hash registry.

    Accepts either a JSON list of hex digests or an object with a
    ``hashes`` list. Plaintext names are never accepted or stored.
    """
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except FileNotFoundError as exc:
        raise GuardConfigError(f"blocked hash registry not found: {path}") from exc
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked hash registry is not valid JSON: {path}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError("blocked hash registry must be a list or an object with 'hashes'")

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash registry entries must be strings")
        value = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", value):
            raise GuardConfigError("blocked hash registry entries must be 64-char hex digests")
        hashes.add(value)
    return hashes


def iter_files(root: str, surfaces: Iterable[str]) -> Iterator[str]:
    """Yield text files under the configured surfaces, once each."""
    seen: Set[str] = set()
    for surface in surfaces:
        surface_path = os.path.join(root, surface)
        if not os.path.isdir(surface_path):
            continue
        for dirpath, dirnames, filenames in os.walk(surface_path):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for filename in sorted(filenames):
                full_path = os.path.join(dirpath, filename)
                if full_path in seen:
                    continue
                seen.add(full_path)
                ext = os.path.splitext(filename)[1].lower()
                if ext and ext not in TEXT_EXTENSIONS:
                    continue
                yield full_path


def scan_file(path: str, blocked: Set[str]) -> Tuple[int, List[Match]]:
    """Scan one file. Returns (hashes_compared, matches)."""
    compared = 0
    matches: List[Match] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = sha256_hex(token)
                    compared += 1
                    if digest in blocked:
                        matches.append(
                            Match(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
                        )
    except OSError:
        # Unreadable files are skipped; the guard reports only what it read.
        return compared, matches
    return compared, matches


def scan(root: str, blocked: Set[str], surfaces: Sequence[str]) -> ScanReport:
    files_scanned = 0
    hashes_compared = 0
    matches: List[Match] = []
    for path in iter_files(root, surfaces):
        files_scanned += 1
        compared, file_matches = scan_file(path, blocked)
        hashes_compared += compared
        matches.extend(file_matches)
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=matches,
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (hashes only, never plaintext)."
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="Root directory to scan (default: current working directory).",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help="Path to the blocked-hash registry JSON.",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="Surface directory to scan (repeatable). Defaults to the built-in surface set.",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    report = scan(args.root, blocked, surfaces)
    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
