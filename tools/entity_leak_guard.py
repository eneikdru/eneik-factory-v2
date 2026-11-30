#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Scans repository artifacts for blocked entity names without ever storing or
printing those names in plaintext. The blocklist holds only salted SHA-256
digests; matching is done by tokenising candidate text and hashing each token
with the same salt.

Exit codes:
  0 - clean scan
  1 - blocked token(s) found
  2 - scan target missing / unreadable (fail loudly, never silently pass)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_SALT = "eneik-entity-leak-guard-v1"

# Salted SHA-256 digests of blocked entity names (hex, lowercase).
# Plaintext names are NEVER stored here. Populate via:
#   python tools/entity_leak_guard.py --hash-name '<name>'
BLOCKED_DIGESTS: frozenset[str] = frozenset()

SKIP_DIRS = {".git", "node_modules", "target", "build", "dist", ".venv", "__pycache__"}
TEXT_SUFFIXES = {
    ".py", ".java", ".kt", ".js", ".ts", ".svelte", ".json", ".yml", ".yaml",
    ".md", ".txt", ".properties", ".xml", ".html", ".css", ".sh", ".toml", ".cfg", ".ini",
}


def resolve_salt(explicit: str | None) -> str:
    if explicit:
        return explicit
    return os.environ.get(DEFAULT_SALT_ENV, DEFAULT_SALT)


def digest_token(token: str, salt: str) -> str:
    return hashlib.sha256((salt + "\x00" + token).encode("utf-8")).hexdigest()


def iter_tokens(line: str) -> Iterator[str]:
    """Yield candidate tokens: whole words plus the raw stripped line."""
    stripped = line.strip()
    if stripped:
        yield stripped
    current: List[str] = []
    for ch in line:
        if ch.isalnum() or ch in "_-":
            current.append(ch)
        else:
            if current:
                yield "".join(current)
                current = []
    if current:
        yield "".join(current)


def iter_files(root: Path) -> Iterator[Path]:
    if root.is_file():
        yield root
        return
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            path = Path(dirpath) / name
            if path.suffix.lower() in TEXT_SUFFIXES:
                yield path


def scan_file(path: Path, blocked: frozenset[str], salt: str) -> List[Tuple[int, str]]:
    hits: List[Tuple[int, str]] = []
    try:
        with path.open("r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in iter_tokens(line):
                    if digest_token(token, salt) in blocked:
                        hits.append((lineno, token))
                        break
    except OSError as exc:
        raise SystemExit(f"entity_leak_guard: cannot read {path}: {exc}") from exc
    return hits


def run(targets: Sequence[str], blocked: frozenset[str], salt: str) -> int:
    missing = [t for t in targets if not Path(t).exists()]
    if missing:
        for path in missing:
            print(f"entity_leak_guard: scan target does not exist: {path}", file=sys.stderr)
        return 2

    scanned = 0
    violations = 0
    for target in targets:
        for path in iter_files(Path(target)):
            scanned += 1
            for lineno, token in scan_file(path, blocked, salt):
                violations += 1
                # Never print the plaintext token; only its digest prefix.
                marker = digest_token(token, salt)[:12]
                print(f"LEAK {path}:{lineno} digest={marker}")

    if violations:
        print(f"entity_leak_guard: {violations} blocked token(s) found in {scanned} file(s)", file=sys.stderr)
        return 1

    print(f"entity_leak_guard: clean - scanned {scanned} artifact(s), 0 blocked tokens")
    return 0


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("targets", nargs="*", default=["."], help="Files or directories to scan")
    parser.add_argument("--salt", default=None, help="Salt for digesting tokens (default: env or built-in)")
    parser.add_argument("--hash-name", default=None, help="Print the salted digest for a name and exit")
    args = parser.parse_args(list(argv) if argv is not None else None)

    salt = resolve_salt(args.salt)
    if args.hash_name is not None:
        print(digest_token(args.hash_name, salt))
        return 0

    targets = args.targets or ["."]
    return run(targets, BLOCKED_DIGESTS, salt)


if __name__ == "__main__":
    raise SystemExit(main())
