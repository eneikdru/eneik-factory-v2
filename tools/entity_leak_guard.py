#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Scans repository artifacts for blocked entity names without ever storing the
names themselves. The blocklist contains only salted SHA-256 digests, so the
guard cannot become the leak it is meant to prevent.

Usage:
    python3 tools/entity_leak_guard.py [--blocklist PATH] [--salt-env VAR] TARGET [TARGET ...]

Exit codes:
    0  clean scan
    1  leak(s) detected
    2  usage / configuration / missing target error (fail loudly)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_BLOCKLIST = Path(__file__).resolve().parent / "entity_leak_blocklist.txt"
DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
FALLBACK_SALT = "eneik-factory-v2-entity-leak-guard"

# Directories that are never scanned: VCS metadata, dependency caches, build output.
SKIP_DIR_NAMES = {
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
}

# Binary-ish extensions we refuse to read as text.
SKIP_SUFFIXES = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".webp",
    ".ico",
    ".pdf",
    ".zip",
    ".gz",
    ".jar",
    ".class",
    ".so",
    ".dll",
    ".exe",
    ".woff",
    ".woff2",
    ".ttf",
}

# Token characters that may appear inside an entity name.
TOKEN_CHARS = set("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-")


def resolve_salt(salt_env: str) -> str:
    """Return the salt used for digesting candidate tokens.

    The salt is read from the environment so operators can rotate it without
    editing source. A deterministic fallback keeps local runs reproducible.
    """
    value = os.environ.get(salt_env)
    if value:
        return value
    return FALLBACK_SALT


def digest_token(token: str, salt: str) -> str:
    """Return the salted SHA-256 hex digest of a lowercased token."""
    material = f"{salt}:{token.lower()}".encode("utf-8")
    return hashlib.sha256(material).hexdigest()


def load_blocklist(path: Path) -> set[str]:
    """Load salted digests from the blocklist file.

    Blank lines and lines starting with '#' are ignored. Every remaining line
    must be a 64-character lowercase hex digest; anything else is a hard error
    so a malformed blocklist cannot silently disable the guard.
    """
    if not path.is_file():
        raise SystemExit(f"error: blocklist not found: {path}")

    digests: set[str] = set()
    for lineno, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if len(line) != 64 or any(c not in "0123456789abcdef" for c in line):
            raise SystemExit(
                f"error: {path}:{lineno}: expected a 64-char lowercase hex digest"
            )
        digests.add(line)

    if not digests:
        raise SystemExit(f"error: blocklist is empty: {path}")
    return digests


def iter_files(targets: Sequence[str]) -> Iterator[Path]:
    """Yield every scannable file under the given targets.

    A target that does not exist is a hard error: the guard must fail loudly
    rather than silently pass on a typo or a missing checkout.
    """
    for raw in targets:
        target = Path(raw)
        if not target.exists():
            raise SystemExit(f"error: scan target does not exist: {raw}")
        if target.is_file():
            if target.suffix.lower() not in SKIP_SUFFIXES:
                yield target
            continue
        for root, dirnames, filenames in os.walk(target):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
            for name in sorted(filenames):
                candidate = Path(root) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def iter_tokens(line: str) -> Iterator[str]:
    """Yield maximal runs of token characters from a line."""
    buf: List[str] = []
    for ch in line:
        if ch in TOKEN_CHARS:
            buf.append(ch)
        elif buf:
            yield "".join(buf)
            buf.clear()
    if buf:
        yield "".join(buf)


def scan_file(path: Path, digests: set[str], salt: str) -> List[Tuple[int, str]]:
    """Return (line_number, digest) hits for a single file."""
    hits: List[Tuple[int, str]] = []
    try:
        text = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        # Unreadable or non-UTF-8 files are skipped, not treated as clean hits.
        return hits

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_tokens(line):
            candidate = digest_token(token, salt)
            if candidate in digests:
                hits.append((lineno, candidate))
    return hits


def run(targets: Sequence[str], blocklist: Path, salt_env: str) -> int:
    """Execute the scan and return the process exit code."""
    salt = resolve_salt(salt_env)
    digests = load_blocklist(blocklist)

    scanned = 0
    leaks: List[Tuple[Path, int, str]] = []
    for path in iter_files(targets):
        scanned += 1
        for lineno, digest in scan_file(path, digests, salt):
            leaks.append((path, lineno, digest))

    if leaks:
        for path, lineno, digest in leaks:
            print(f"LEAK {path}:{lineno} digest={digest}", file=sys.stderr)
        print(
            f"FAIL: {len(leaks)} leak(s) across {scanned} scanned artifact(s)",
            file=sys.stderr,
        )
        return 1

    print(f"OK: scanned {scanned} artifact(s), no leaks detected")
    return 0


def parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (digest-only blocklist)."
    )
    parser.add_argument(
        "targets",
        nargs="+",
        help="Files or directories to scan.",
    )
    parser.add_argument(
        "--blocklist",
        default=str(DEFAULT_BLOCKLIST),
        help="Path to the digest-only blocklist file.",
    )
    parser.add_argument(
        "--salt-env",
        default=DEFAULT_SALT_ENV,
        help="Environment variable holding the digest salt.",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    return run(args.targets, Path(args.blocklist), args.salt_env)


if __name__ == "__main__":
    raise SystemExit(main())
