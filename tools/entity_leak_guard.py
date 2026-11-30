#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

The guard never stores plaintext blocked names. It stores only salted
SHA-256 digests of them, so the guard's own source cannot become the leak.

Usage:
    python tools/entity_leak_guard.py --blocklist tools/entity_blocklist.json --scan src docs

Exit codes:
    0  clean scan
    1  leak(s) detected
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
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_SALT = "eneik-entity-leak-guard-v1"

# Token boundaries: match a digest candidate as a whole word-ish run of
# letters/digits/underscore/hyphen so we can hash candidate tokens.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{2,}")

SKIP_DIR_NAMES = {".git", "node_modules", "target", "build", "dist", ".venv", "__pycache__"}
SKIP_SUFFIXES = {".png", ".jpg", ".jpeg", ".gif", ".ico", ".pdf", ".zip", ".jar", ".class", ".so", ".dylib", ".dll"}


class GuardError(Exception):
    """Configuration or target error: the guard must fail loudly."""


@dataclass(frozen=True)
class Hit:
    path: str
    line: int
    digest: str


def _salt() -> str:
    return os.environ.get(DEFAULT_SALT_ENV, DEFAULT_SALT)


def digest_token(token: str, salt: str) -> str:
    """Return the salted SHA-256 hex digest of a normalized token."""
    normalized = token.strip().lower()
    return hashlib.sha256((salt + "\x00" + normalized).encode("utf-8")).hexdigest()


def load_blocklist(path: Path) -> set[str]:
    """Load a blocklist of salted digests.

    The file must contain only digests (hex strings). Any entry that is not a
    64-char hex string is rejected so a plaintext name can never be smuggled in.
    """
    if not path.exists():
        raise GuardError(f"blocklist not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise GuardError(f"blocklist is not valid JSON: {path}: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("digests", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardError(f"blocklist must be a JSON list or object with 'digests': {path}")

    digests: set[str] = set()
    for entry in entries:
        if not isinstance(entry, str) or not re.fullmatch(r"[0-9a-f]{64}", entry):
            raise GuardError(
                f"blocklist entry is not a salted SHA-256 digest (plaintext forbidden): {entry!r}"
            )
        digests.add(entry)
    if not digests:
        raise GuardError(f"blocklist is empty: {path}")
    return digests


def iter_files(targets: Sequence[Path]) -> Iterator[Path]:
    for target in targets:
        if not target.exists():
            raise GuardError(f"scan target does not exist: {target}")
        if target.is_file():
            yield target
            continue
        for root, dirs, files in os.walk(target):
            dirs[:] = [d for d in dirs if d not in SKIP_DIR_NAMES]
            for name in files:
                candidate = Path(root) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def scan_file(path: Path, digests: set[str], salt: str) -> List[Hit]:
    hits: List[Hit] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError as exc:
        raise GuardError(f"cannot read scan target: {path}: {exc}") from exc
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            if digest_token(token, salt) in digests:
                hits.append(Hit(path=str(path), line=lineno, digest=digest_token(token, salt)))
    return hits


def run(blocklist: Path, targets: Sequence[Path]) -> int:
    digests = load_blocklist(blocklist)
    files = list(iter_files(targets))
    if not files:
        raise GuardError("no scannable files found in the given targets")

    salt = _salt()
    all_hits: List[Hit] = []
    for file_path in files:
        all_hits.extend(scan_file(file_path, digests, salt))

    if all_hits:
        for hit in all_hits:
            print(f"LEAK {hit.path}:{hit.line} digest={hit.digest}", file=sys.stderr)
        print(
            f"entity_leak_guard: FAILED - {len(all_hits)} leak(s) across {len(files)} file(s)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - scanned {len(files)} file(s), "
        f"{len(digests)} salted digest(s), 0 leaks"
    )
    return 0


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--blocklist", required=True, type=Path, help="JSON file of salted SHA-256 digests")
    parser.add_argument("--scan", required=True, nargs="+", type=Path, help="files or directories to scan")
    args = parser.parse_args(list(argv) if argv is not None else None)

    try:
        return run(args.blocklist, args.scan)
    except GuardError as exc:
        print(f"entity_leak_guard: ERROR - {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
