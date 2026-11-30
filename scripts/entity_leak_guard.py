#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard reads only hashes from the blocked-hash registry. It never reads,
stores or emits a plaintext blocked name. On a match it reports the file path,
the line number and a short hash prefix - never the matched text.

Exit codes:
    0  clean tree (report states how many files and hashes were compared)
    1  at least one blocked hash matched
    2  configuration or usage error (missing registry, unreadable target)

Usage:
    python scripts/entity_leak_guard.py [--root PATH] [--hashes PATH]
                                        [--target PATH ...] [--json]
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass, field
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_HASH_REGISTRY = os.path.join(
    "docs", "factory-2.0", "blocked_hashes.json"
)

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Each entry is a directory or file relative to --root.
DEFAULT_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
    "context-bundles",
    ".github",
)

# File extensions that are treated as text. Binary artefacts are skipped
# because a blocked name cannot be recovered from them by a reader anyway.
TEXT_EXTENSIONS: Set[str] = {
    ".py", ".java", ".kt", ".js", ".jsx", ".ts", ".tsx", ".svelte",
    ".json", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".conf",
    ".md", ".txt", ".rst", ".sql", ".xml", ".html", ".css",
    ".sh", ".bash", ".properties", ".env", ".log", ".csv",
}

# Directories that are never scanned: VCS metadata and dependency trees.
SKIP_DIRS: Set[str] = {
    ".git", "node_modules", "target", "build", "dist", ".venv",
    "venv", "__pycache__", ".mypy_cache", ".pytest_cache",
}

# A token is a maximal run of characters that can form a blocked name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_@.\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Carries no plaintext blocked name."""

    path: str
    line: int
    hash_prefix: str


@dataclass
class ScanReport:
    """Aggregate result of a scan. Safe to print and to log."""

    files_scanned: int = 0
    hashes_compared: int = 0
    matches: List[Match] = field(default_factory=list)

    @property
    def clean(self) -> bool:
        return not self.matches

    def as_dict(self) -> dict:
        return {
            "files_scanned": self.files_scanned,
            "hashes_compared": self.hashes_compared,
            "match_count": len(self.matches),
            "matches": [
                {
                    "path": m.path,
                    "line": m.line,
                    "hash_prefix": m.hash_prefix,
                }
                for m in self.matches
            ],
        }


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 of a normalized token."""
    return hashlib.sha256(value.strip().lower().encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the set of blocked SHA-256 hashes from the registry file.

    The registry is expected to be a JSON object with a ``hashes`` list, or a
    bare JSON list of hex strings. Only hashes are ever read; the guard never
    needs the plaintext names they were derived from.
    """
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except FileNotFoundError as exc:
        raise SystemExit(f"leak-guard: hash registry not found: {path}") from exc
    except json.JSONDecodeError as exc:
        raise SystemExit(f"leak-guard: hash registry is not valid JSON: {path}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise SystemExit(
            f"leak-guard: hash registry must be a list or an object with 'hashes': {path}"
        )

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            continue
        normalized = entry.strip().lower()
        if len(normalized) == 64 and all(c in "0123456789abcdef" for c in normalized):
            hashes.add(normalized)
    if not hashes:
        raise SystemExit(f"leak-guard: hash registry contains no usable hashes: {path}")
    return hashes


def iter_target_files(root: str, targets: Sequence[str]) -> Iterator[str]:
    """Yield every scannable text file under the given targets."""
    for target in targets:
        absolute = os.path.join(root, target)
        if os.path.isfile(absolute):
            yield absolute
            continue
        if not os.path.isdir(absolute):
            continue
        for dirpath, dirnames, filenames in os.walk(absolute):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for filename in filenames:
                extension = os.path.splitext(filename)[1].lower()
                if extension in TEXT_EXTENSIONS:
                    yield os.path.join(dirpath, filename)


def scan_file(path: str, blocked: Set[str], root: str) -> Iterator[Match]:
    """Scan one file, yielding a Match per blocked-hash hit."""
    relative = os.path.relpath(path, root)
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for line_number, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = sha256_hex(token)
                    if digest in blocked:
                        yield Match(
                            path=relative,
                            line=line_number,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
    except OSError as exc:
        raise SystemExit(f"leak-guard: cannot read {relative}: {exc}") from exc


def scan(
    root: str,
    targets: Sequence[str],
    blocked: Set[str],
) -> ScanReport:
    """Run the single leak-guard implementation over all targets."""
    report = ScanReport(hashes_compared=len(blocked))
    for path in iter_target_files(root, targets):
        report.files_scanned += 1
        report.matches.extend(scan_file(path, blocked, root))
    return report


def format_report(report: ScanReport) -> str:
    """Render a report that contains hashes and file references only."""
    lines: List[str] = []
    for match in report.matches:
        lines.append(
            f"LEAK {match.path}:{match.line} hash_prefix={match.hash_prefix}"
        )
    if report.clean:
        lines.append(
            "leak-guard: clean - "
            f"{report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
    else:
        lines.append(
            "leak-guard: FAILED - "
            f"{len(report.matches)} match(es) across "
            f"{report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
    return "\n".join(lines)


def parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (reports hashes only)."
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--hashes",
        default=None,
        help="path to the blocked-hash registry (default: docs/factory-2.0/blocked_hashes.json)",
    )
    parser.add_argument(
        "--target",
        action="append",
        default=None,
        help="target path relative to --root (repeatable; default: built-in surfaces)",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="emit the report as JSON instead of text",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    root = os.path.abspath(args.root)
    registry = args.hashes or os.path.join(root, DEFAULT_HASH_REGISTRY)
    targets = tuple(args.target) if args.target else DEFAULT_TARGETS

    blocked = load_blocked_hashes(registry)
    report = scan(root, targets, blocked)

    if args.json:
        print(json.dumps(report.as_dict(), indent=2, sort_keys=True))
    else:
        print(format_report(report))

    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
