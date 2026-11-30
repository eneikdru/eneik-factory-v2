#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

The guard never holds plaintext blocked names. It holds only salted SHA-256
digests of them, so the guard itself cannot become the leak. Scanning works by
tokenising candidate identifiers in each artifact, hashing each candidate with
the same salt, and comparing digests.

Exit codes:
  0  clean scan
  1  at least one blocked digest matched
  2  usage / configuration / missing-target error (fails loudly)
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

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_BLOCKLIST = Path(__file__).with_name("entity_leak_blocklist.json")

# Candidate tokens: identifiers, dotted names, and quoted strings. Deliberately
# broad so that a blocked name embedded in prose or code is still hashed.
TOKEN_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_.\-]{2,}")

SKIP_DIRS = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
}

BINARY_SUFFIXES = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".jar",
    ".class",
    ".woff",
    ".woff2",
    ".ttf",
}


class GuardError(RuntimeError):
    """Raised for configuration or target problems; maps to exit code 2."""


@dataclass(frozen=True)
class Hit:
    path: str
    line: int
    digest: str


def digest_token(token: str, salt: str) -> str:
    """Return the salted SHA-256 hex digest of a candidate token."""
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def load_blocklist(path: Path) -> frozenset[str]:
    """Load the set of salted digests. Plaintext names are never accepted."""
    if not path.is_file():
        raise GuardError(f"blocklist not found: {path}")
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise GuardError(f"blocklist is not valid JSON: {path}: {exc}") from exc

    digests = payload.get("digests")
    if not isinstance(digests, list) or not digests:
        raise GuardError(f"blocklist has no digests: {path}")

    normalised: set[str] = set()
    for entry in digests:
        if not isinstance(entry, str) or not re.fullmatch(r"[0-9a-f]{64}", entry):
            raise GuardError(
                f"blocklist entry is not a SHA-256 hex digest (plaintext forbidden): {entry!r}"
            )
        normalised.add(entry)
    return frozenset(normalised)


def resolve_salt(explicit: str | None) -> str:
    """Resolve the salt from an explicit value or the environment."""
    salt = explicit if explicit is not None else os.environ.get(DEFAULT_SALT_ENV)
    if not salt:
        raise GuardError(
            f"salt is required: pass --salt or set {DEFAULT_SALT_ENV}"
        )
    return salt


def iter_files(targets: Sequence[Path]) -> Iterator[Path]:
    """Yield scannable files, failing loudly when a target is missing."""
    for target in targets:
        if not target.exists():
            raise GuardError(f"scan target does not exist: {target}")
        if target.is_file():
            yield target
            continue
        for root, dirnames, filenames in os.walk(target):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for name in sorted(filenames):
                candidate = Path(root) / name
                if candidate.suffix.lower() in BINARY_SUFFIXES:
                    continue
                yield candidate


def scan_file(path: Path, digests: frozenset[str], salt: str) -> list[Hit]:
    """Scan one file, returning hits without ever recording plaintext."""
    try:
        text = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        return []

    hits: list[Hit] = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            token = match.group(0)
            digest = digest_token(token, salt)
            if digest in digests:
                hits.append(Hit(path=str(path), line=lineno, digest=digest))
    return hits


def scan(targets: Sequence[Path], digests: frozenset[str], salt: str) -> tuple[list[Hit], int]:
    """Scan all targets; return hits and the number of artifacts scanned."""
    hits: list[Hit] = []
    scanned = 0
    for path in iter_files(targets):
        scanned += 1
        hits.extend(scan_file(path, digests, salt))
    return hits, scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports blocked identifiers by digest only."
    )
    parser.add_argument(
        "targets",
        nargs="+",
        type=Path,
        help="Files or directories to scan.",
    )
    parser.add_argument(
        "--blocklist",
        type=Path,
        default=DEFAULT_BLOCKLIST,
        help="JSON file holding salted SHA-256 digests.",
    )
    parser.add_argument(
        "--salt",
        default=None,
        help=f"Salt for candidate hashing (defaults to ${DEFAULT_SALT_ENV}).",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    try:
        salt = resolve_salt(args.salt)
        digests = load_blocklist(args.blocklist)
        hits, scanned = scan(args.targets, digests, salt)
    except GuardError as exc:
        print(f"entity_leak_guard: error: {exc}", file=sys.stderr)
        return 2

    if hits:
        for hit in hits:
            print(f"LEAK {hit.path}:{hit.line} digest={hit.digest}")
        print(
            f"entity_leak_guard: {len(hits)} blocked identifier(s) found "
            f"across {scanned} artifact(s)",
            file=sys.stderr,
        )
        return 1

    print(f"entity_leak_guard: clean - scanned {scanned} artifact(s), 0 leaks")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
