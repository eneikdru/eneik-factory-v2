#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
name. Blocked names are supplied only as SHA-256 digests (hex). Candidate
tokens are extracted from each artefact, hashed, and compared against the
blocked digest set. Output is restricted to file path, line number and a
short hash prefix of the match - never a plaintext blocked name.

Exit codes:
  0 - clean tree, no blocked hash token found
  1 - at least one blocked hash token found (blocking)
  2 - usage / configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass, field
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Extensions are matched case-insensitively.
DEFAULT_EXTENSIONS: Tuple[str, ...] = (
    ".py", ".js", ".ts", ".tsx", ".jsx", ".svelte", ".java", ".kt",
    ".go", ".rs", ".rb", ".php", ".cs", ".c", ".h", ".cpp", ".hpp",
    ".sh", ".bash", ".zsh", ".ps1",
    ".json", ".jsonl", ".yaml", ".yml", ".toml", ".ini", ".cfg",
    ".properties", ".xml", ".html", ".css", ".md", ".txt", ".rst",
    ".prompt", ".tmpl", ".tpl", ".log", ".ndjson", ".bundle",
)

# Directories never scanned: VCS internals, dependency caches, build output.
DEFAULT_EXCLUDED_DIRS: Tuple[str, ...] = (
    ".git", ".hg", ".svn", "node_modules", "target", "build", "dist",
    "out", ".venv", "venv", "__pycache__", ".mypy_cache", ".pytest_cache",
    ".gradle", ".idea", ".vscode",
)

# A candidate token is a maximal run of identifier-ish characters. This is
# deliberately broad so that names embedded in prompts, logs and bundles are
# still extracted; hashing keeps the comparison blind.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


@dataclass
class ScanReport:
    files_scanned: int = 0
    hashes_compared: int = 0
    matches: List[Match] = field(default_factory=list)

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines: List[str] = []
        for m in self.matches:
            lines.append(f"LEAK {m.path}:{m.line} sha256:{m.hash_prefix}")
        lines.append(
            f"entity_leak_guard: files_scanned={self.files_scanned} "
            f"hashes_compared={self.hashes_compared} "
            f"matches={len(self.matches)}"
        )
        return "\n".join(lines)


def _sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(source: str) -> Set[str]:
    """Load blocked names as SHA-256 hex digests.

    ``source`` is either a path to a JSON file or a JSON string. Accepted
    shapes: a list of hex digests, or an object with a ``blocked_hashes``
    list. Plaintext names are rejected so the guard never holds a real name.
    """
    raw: object
    if os.path.exists(source):
        with open(source, "r", encoding="utf-8") as fh:
            raw = json.load(fh)
    else:
        raw = json.loads(source)

    if isinstance(raw, dict):
        raw = raw.get("blocked_hashes", [])
    if not isinstance(raw, list):
        raise ValueError("blocked hash source must be a list or an object with 'blocked_hashes'")

    digests: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("blocked hash entries must be strings")
        value = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", value):
            # Refuse anything that is not a full SHA-256 digest: this is the
            # invariant that keeps plaintext names out of the guard.
            raise ValueError("blocked hash entries must be 64-char SHA-256 hex digests")
        digests.add(value)
    return digests


def iter_files(
    roots: Sequence[str],
    extensions: Sequence[str],
    excluded_dirs: Sequence[str],
) -> Iterator[str]:
    ext_set = {e.lower() for e in extensions}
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


def scan_file(path: str, blocked: Set[str]) -> Tuple[int, List[Match]]:
    """Scan one file. Returns (hashes_compared, matches)."""
    compared = 0
    matches: List[Match] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            for lineno, line in enumerate(fh, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = _sha256_hex(token)
                    compared += 1
                    if digest in blocked:
                        matches.append(
                            Match(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
                        )
    except OSError as exc:
        # Never echo file contents; only the path and the OS error class.
        print(f"entity_leak_guard: cannot read {path}: {type(exc).__name__}", file=sys.stderr)
    return compared, matches


def scan(roots: Sequence[str], blocked: Set[str], extensions: Sequence[str], excluded_dirs: Sequence[str]) -> ScanReport:
    report = ScanReport()
    for path in iter_files(roots, extensions, excluded_dirs):
        report.files_scanned += 1
        compared, matches = scan_file(path, blocked)
        report.hashes_compared += compared
        report.matches.extend(matches)
    return report


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        help="Path to a JSON file (or inline JSON) of SHA-256 hex digests of blocked names",
    )
    parser.add_argument(
        "--root",
        action="append",
        default=None,
        help="Root path to scan (repeatable). Defaults to the current directory.",
    )
    parser.add_argument(
        "--extensions",
        default=",".join(DEFAULT_EXTENSIONS),
        help="Comma-separated file extensions to scan",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        default=None,
        help="Directory name to exclude (repeatable)",
    )
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except (ValueError, OSError, json.JSONDecodeError) as exc:
        print(f"entity_leak_guard: invalid blocked hash source: {exc}", file=sys.stderr)
        return 2

    roots = args.root or ["."]
    extensions = [e.strip() for e in args.extensions.split(",") if e.strip()]
    excluded = list(DEFAULT_EXCLUDED_DIRS) + list(args.exclude_dir or [])

    report = scan(roots, blocked, extensions, excluded)
    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
