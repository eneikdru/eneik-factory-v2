#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
name. The guard's own source, stdout and log output contain hashes and file
references only.

Exit codes:
    0  clean tree; report states how many files and hashes were compared
    1  at least one blocked hash matched; report lists path, line, hash prefix
    2  configuration or usage error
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

# Surfaces the single implementation must cover: code, prompts, logs and
# context bundles. Extensions are matched case-insensitively.
DEFAULT_EXTENSIONS: Tuple[str, ...] = (
    ".py", ".java", ".kt", ".js", ".mjs", ".cjs", ".ts", ".svelte",
    ".json", ".yaml", ".yml", ".toml", ".xml", ".properties", ".md",
    ".txt", ".log", ".sql", ".sh", ".html", ".css", ".env",
)

DEFAULT_EXCLUDED_DIRS: Tuple[str, ...] = (
    ".git", ".eneik", "node_modules", "target", "build", "dist",
    ".venv", "venv", "__pycache__", ".idea", ".gradle",
)

# A token is a maximal run of characters that can plausibly form a name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class Match:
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


def _sha256_hex(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the blocked-hash set. Accepts a JSON list or {"hashes": [...]}."""
    with open(path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)
    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise ValueError("blocked hashes file must be a JSON list or object")
    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("blocked hash entries must be strings")
        value = entry.strip().lower()
        if len(value) != 64 or any(c not in "0123456789abcdef" for c in value):
            raise ValueError("blocked hash entries must be 64-char hex digests")
        hashes.add(value)
    return hashes


def iter_files(
    roots: Sequence[str],
    extensions: Sequence[str],
    excluded_dirs: Sequence[str],
) -> Iterator[str]:
    excluded = {d.lower() for d in excluded_dirs}
    allowed = {e.lower() for e in extensions}
    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d.lower() not in excluded]
            for name in filenames:
                if os.path.splitext(name)[1].lower() in allowed:
                    yield os.path.join(dirpath, name)


def scan_file(path: str, blocked: Set[str]) -> Tuple[int, List[Match]]:
    """Return (hashes_compared, matches) for one file."""
    compared = 0
    matches: List[Match] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    compared += 1
                    digest = _sha256_hex(token)
                    if digest in blocked:
                        matches.append(
                            Match(
                                path=path,
                                line=lineno,
                                hash_prefix=digest[:HASH_PREFIX_LEN],
                            )
                        )
    except OSError as exc:
        print(f"entity_leak_guard: cannot read {path}: {exc.strerror}", file=sys.stderr)
    return compared, matches


def scan(roots: Sequence[str], blocked: Set[str], extensions: Sequence[str], excluded_dirs: Sequence[str]) -> ScanReport:
    files_scanned = 0
    hashes_compared = 0
    all_matches: List[Match] = []
    for path in iter_files(roots, extensions, excluded_dirs):
        files_scanned += 1
        compared, matches = scan_file(path, blocked)
        hashes_compared += compared
        all_matches.extend(matches)
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(all_matches),
    )


def format_report(report: ScanReport) -> str:
    lines: List[str] = []
    for match in report.matches:
        lines.append(f"LEAK {match.path}:{match.line} hash={match.hash_prefix}")
    if report.ok:
        lines.append(
            "entity_leak_guard: clean "
            f"files={report.files_scanned} hashes_compared={report.hashes_compared}"
        )
    else:
        lines.append(
            "entity_leak_guard: blocked "
            f"matches={len(report.matches)} files={report.files_scanned} "
            f"hashes_compared={report.hashes_compared}"
        )
    return "\n".join(lines)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard",
        description="Blind SHA-256 leak guard over code, prompts, logs and context bundles.",
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=DEFAULT_BLOCKED_HASHES,
        help="Path to the blocked-hash JSON file.",
    )
    parser.add_argument(
        "--extension",
        action="append",
        dest="extensions",
        help="Restrict to this extension (repeatable). Defaults cover all surfaces.",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        dest="excluded_dirs",
        help="Directory name to skip (repeatable).",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: cannot load blocked hashes: {exc}", file=sys.stderr)
        return 2
    extensions = tuple(args.extensions) if args.extensions else DEFAULT_EXTENSIONS
    excluded = tuple(args.excluded_dirs) if args.excluded_dirs else DEFAULT_EXCLUDED_DIRS
    report = scan(args.roots, blocked, extensions, excluded)
    print(format_report(report))
    return 0 if report.ok else 1


if __name__ == "__main__":
    sys.exit(main())
