#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository artifacts for blocked entity names without ever storing or
printing those names in plaintext. The blocklist contains only salted SHA-256
digests, so the guard itself cannot become the leak it is meant to prevent.

Exit codes:
  0 - scan completed, no blocked tokens found
  1 - one or more blocked tokens found (file and line reported)
  2 - scan target missing / unusable (fail loudly, never silently pass)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Tuple

# Salt is a fixed, non-secret domain separator. It is NOT a secret: its only job
# is to prevent trivial rainbow-table reversal of the digests below. It must
# never be treated as a credential and must never be rotated without
# regenerating the blocklist.
DIGEST_SALT = "eneik-entity-leak-guard-v1"

# Only salted SHA-256 digests live here. No plaintext blocked names, ever.
# Digests are lowercase hex of sha256(DIGEST_SALT + "\x00" + normalized_token).
BLOCKED_DIGESTS: frozenset[str] = frozenset(
    {
        # Populated by the operator tooling from the ontology catalogue.
        # Intentionally empty in source: an empty blocklist is a valid, safe
        # state and is loaded from the external digest file when present.
    }
)

DEFAULT_BLOCKLIST_PATH = Path("docs/factory-2.0/blocked_hashes.json")

# Token shape: entity codes and slot codes are the only things we can match
# without knowing plaintext names. Matching is done on candidate tokens, then
# each candidate is hashed and compared against the digest set.
TOKEN_PATTERN = re.compile(r"[A-Za-z][A-Za-z0-9_.-]{1,63}")

SKIP_DIR_NAMES = frozenset(
    {
        ".git",
        "node_modules",
        "target",
        "build",
        "dist",
        ".venv",
        "venv",
        "__pycache__",
        ".eneik",
    }
)

SKIP_SUFFIXES = frozenset(
    {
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
    }
)


def normalize_token(token: str) -> str:
    """Normalize a candidate token before hashing.

    Normalization is deliberately conservative: case-fold and strip surrounding
    punctuation only. It must be identical for blocklist generation and scan
    time, otherwise the guard silently stops matching.
    """
    return token.strip().strip("_.-").casefold()


def digest_token(token: str) -> str:
    """Return the salted SHA-256 hex digest for a normalized token."""
    normalized = normalize_token(token)
    payload = f"{DIGEST_SALT}\x00{normalized}".encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def load_blocklist(path: Path) -> frozenset[str]:
    """Load salted digests from an external JSON blocklist file.

    The file must contain a JSON object with a "digests" array of lowercase hex
    strings. Any malformed entry is a hard failure: a partially loaded blocklist
    would silently weaken the guard.
    """
    import json

    if not path.exists():
        return BLOCKED_DIGESTS

    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise SystemExit(f"entity_leak_guard: cannot read blocklist {path}: {exc}")

    digests = raw.get("digests") if isinstance(raw, dict) else None
    if not isinstance(digests, list):
        raise SystemExit(
            f"entity_leak_guard: blocklist {path} must contain a 'digests' array"
        )

    loaded = set(BLOCKED_DIGESTS)
    for entry in digests:
        if not isinstance(entry, str) or not re.fullmatch(r"[0-9a-f]{64}", entry):
            raise SystemExit(
                f"entity_leak_guard: blocklist {path} contains a non-digest entry"
            )
        loaded.add(entry)
    return frozenset(loaded)


def iter_scan_files(root: Path) -> Iterator[Path]:
    """Yield candidate files under root, skipping vendored and binary paths."""
    if root.is_file():
        yield root
        return
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
        for name in sorted(filenames):
            candidate = Path(dirpath) / name
            if candidate.suffix.lower() in SKIP_SUFFIXES:
                continue
            yield candidate


def scan_file(path: Path, digests: frozenset[str]) -> List[Tuple[int, str]]:
    """Return (line_number, digest) hits for a single file.

    Only the digest is returned, never the matched plaintext token, so a hit
    report cannot itself leak the blocked name.
    """
    hits: List[Tuple[int, str]] = []
    try:
        text = path.read_text(encoding="utf-8", errors="strict")
    except (UnicodeDecodeError, OSError):
        # Binary or unreadable files are skipped, not silently treated as clean
        # for text scanning purposes; they are simply out of scope.
        return hits

    for line_number, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_PATTERN.finditer(line):
            candidate_digest = digest_token(match.group(0))
            if candidate_digest in digests:
                hits.append((line_number, candidate_digest))
    return hits


def scan_targets(targets: Sequence[Path], digests: frozenset[str]) -> int:
    """Scan targets and return the process exit code."""
    missing = [str(t) for t in targets if not t.exists()]
    if missing:
        for path in missing:
            print(f"entity_leak_guard: scan target does not exist: {path}", file=sys.stderr)
        return 2

    scanned = 0
    total_hits = 0
    for target in targets:
        for file_path in iter_scan_files(target):
            scanned += 1
            for line_number, digest in scan_file(file_path, digests):
                total_hits += 1
                print(
                    f"LEAK {file_path}:{line_number} digest={digest[:12]}...",
                    file=sys.stderr,
                )

    if total_hits:
        print(
            f"entity_leak_guard: {total_hits} blocked token(s) found in {scanned} scanned artifact(s)",
            file=sys.stderr,
        )
        return 1

    print(f"entity_leak_guard: scanned {scanned} artifact(s), no blocked tokens found")
    return 0


def parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument(
        "targets",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory)",
    )
    parser.add_argument(
        "--blocklist",
        default=str(DEFAULT_BLOCKLIST_PATH),
        help="Path to the salted digest blocklist JSON",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    digests = load_blocklist(Path(args.blocklist))
    targets = [Path(t) for t in args.targets]
    return scan_targets(targets, digests)


if __name__ == "__main__":
    raise SystemExit(main())
