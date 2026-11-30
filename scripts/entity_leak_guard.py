#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
blocked name.

The guard is deliberately blind: it never loads, stores or emits plaintext
blocked names. It only knows their SHA-256 digests (from
``docs/factory-2.0/blocked_hashes.json``) and reports matches as
``path:line:hash_prefix``.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found (hard blocking gate)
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
from pathlib import Path
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

DEFAULT_HASH_FILE = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation: source code, prompts,
# logs and context bundles. Extensions are matched case-insensitively.
DEFAULT_INCLUDE_SUFFIXES: Tuple[str, ...] = (
    ".py", ".pyi",
    ".java", ".kt", ".kts",
    ".js", ".jsx", ".mjs", ".cjs", ".ts", ".tsx",
    ".svelte", ".vue",
    ".go", ".rs", ".rb", ".php", ".cs", ".scala",
    ".c", ".h", ".cc", ".cpp", ".hpp",
    ".sh", ".bash", ".zsh", ".ps1",
    ".sql", ".yaml", ".yml", ".json", ".toml", ".ini", ".cfg",
    ".properties", ".xml", ".html", ".css", ".md", ".txt",
    ".log", ".prompt", ".jinja", ".j2", ".tmpl",
)

DEFAULT_EXCLUDE_DIRS: Tuple[str, ...] = (
    ".git", ".hg", ".svn",
    "node_modules", "target", "build", "dist", "out",
    ".venv", "venv", "__pycache__", ".mypy_cache", ".pytest_cache",
    ".idea", ".gradle",
)

# Tokenisation: split on anything that is not a word character, dot, dash or
# at-sign. This keeps identifiers, dotted names and e-mail-like tokens whole
# while still catching names embedded in prose, prompts and log lines.
_TOKEN_RE = re.compile(r"[A-Za-z0-9_.@\-]+")


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}:{self.hash_prefix}"


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


# ---------------------------------------------------------------------------
# Hash loading
# ---------------------------------------------------------------------------


def _normalise_hash(value: str) -> Optional[str]:
    """Return a lowercase 64-char hex digest, or None if not a SHA-256 hex."""
    if not isinstance(value, str):
        return None
    candidate = value.strip().lower()
    if len(candidate) != 64:
        return None
    if any(ch not in "0123456789abcdef" for ch in candidate):
        return None
    return candidate


def _extract_hashes(payload: object) -> Set[str]:
    """Collect SHA-256 hex digests from a JSON payload of any common shape."""
    found: Set[str] = set()

    def visit(node: object) -> None:
        if isinstance(node, str):
            digest = _normalise_hash(node)
            if digest is not None:
                found.add(digest)
            return
        if isinstance(node, dict):
            for key, value in node.items():
                # Keys may themselves be digests in a map-shaped file.
                digest = _normalise_hash(key) if isinstance(key, str) else None
                if digest is not None:
                    found.add(digest)
                visit(value)
            return
        if isinstance(node, (list, tuple, set)):
            for item in node:
                visit(item)

    visit(payload)
    return found


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load the set of blocked SHA-256 digests. Never reads plaintext names."""
    if not path.exists():
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc
    hashes = _extract_hashes(payload)
    if not hashes:
        raise GuardConfigError(f"blocked hash file {path} contains no SHA-256 digests")
    return hashes


# ---------------------------------------------------------------------------
# Scanning
# ---------------------------------------------------------------------------


def _iter_files(
    roots: Sequence[Path],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[Path]:
    """Yield candidate files under the given roots, deduplicated by real path."""
    seen: Set[str] = set()
    suffixes = tuple(s.lower() for s in include_suffixes)
    excluded = set(exclude_dirs)

    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            candidates: Iterable[Path] = (root,)
        else:
            candidates = root.rglob("*")
        for candidate in candidates:
            if not candidate.is_file():
                continue
            if any(part in excluded for part in candidate.parts):
                continue
            if suffixes and candidate.suffix.lower() not in suffixes:
                continue
            try:
                real = str(candidate.resolve())
            except OSError:
                real = str(candidate)
            if real in seen:
                continue
            seen.add(real)
            yield candidate


def _hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def scan_file(
    path: Path,
    blocked: Set[str],
    hash_prefix_len: int,
) -> List[Match]:
    """Scan one file for blocked hashes. Returns hash-only matches."""
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in _TOKEN_RE.findall(line):
            digest = _hash_token(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=line_no,
                        hash_prefix=digest[:hash_prefix_len],
                    )
                )
    return matches


def scan(
    roots: Sequence[Path],
    blocked: Set[str],
    include_suffixes: Sequence[str] = DEFAULT_INCLUDE_SUFFIXES,
    exclude_dirs: Sequence[str] = DEFAULT_EXCLUDE_DIRS,
    hash_prefix_len: int = DEFAULT_HASH_PREFIX_LEN,
) -> Tuple[List[Match], int]:
    """Scan all roots. Returns (matches, files_compared)."""
    matches: List[Match] = []
    files_compared = 0
    for path in _iter_files(roots, include_suffixes, exclude_dirs):
        files_compared += 1
        matches.extend(scan_file(path, blocked, hash_prefix_len))
    return matches, files_compared


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard",
        description=(
            "Blind SHA-256 leak guard: compares blocked-name hashes against "
            "scanned artefacts and reports hash-only matches."
        ),
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--hashes",
        default=str(DEFAULT_HASH_FILE),
        help=f"Path to blocked SHA-256 hash file (default: {DEFAULT_HASH_FILE}).",
    )
    parser.add_argument(
        "--hash-prefix-len",
        type=int,
        default=DEFAULT_HASH_PREFIX_LEN,
        help="Number of hash hex chars to print per match (default: 12).",
    )
    parser.add_argument(
        "--include-suffix",
        action="append",
        dest="include_suffixes",
        default=None,
        help="Restrict to this file suffix (repeatable). Default: built-in set.",
    )
    parser.add_argument(
        "--exclude-dir",
        action="append",
        dest="exclude_dirs",
        default=None,
        help="Additional directory name to skip (repeatable).",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = _build_parser()
    args = parser.parse_args(argv)

    if args.hash_prefix_len < 4 or args.hash_prefix_len > 64:
        print("entity_leak_guard: --hash-prefix-len must be between 4 and 64", file=sys.stderr)
        return 2

    try:
        blocked = load_blocked_hashes(Path(args.hashes))
    except GuardConfigError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return 2

    include_suffixes = (
        tuple(args.include_suffixes)
        if args.include_suffixes
        else DEFAULT_INCLUDE_SUFFIXES
    )
    exclude_dirs = list(DEFAULT_EXCLUDE_DIRS)
    if args.exclude_dirs:
        exclude_dirs.extend(args.exclude_dirs)

    roots = [Path(r) for r in args.roots]
    matches, files_compared = scan(
        roots=roots,
        blocked=blocked,
        include_suffixes=include_suffixes,
        exclude_dirs=exclude_dirs,
        hash_prefix_len=args.hash_prefix_len,
    )

    if matches:
        for match in matches:
            print(match.render())
        print(
            f"entity_leak_guard: FAIL - {len(matches)} blocked hash match(es) "
            f"across {files_compared} file(s) compared against {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_compared} file(s) compared against "
        f"{len(blocked)} blocked hash(es), no matches"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
