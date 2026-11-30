#!/usr/bin/env python3
"""Blocked-hash leak guard.

Scans a set of files for tokens whose SHA-256 digest appears in the blocked
hash list. Returns exit code 0 when clean, 1 when a blocked token is found,
2 on usage/IO error. Dependency-free on purpose: it must be wireable into
scripts/audit_pr.py and LocalVerificationRunner as a hard blocking gate
without pulling new abstractions into the build.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Iterable, List, Sequence, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_ERROR = 2


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> List[str]:
    data = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(data, dict):
        raw = data.get("blocked_hashes", [])
    else:
        raw = data
    hashes = []
    for item in raw:
        if not isinstance(item, str):
            raise ValueError("blocked hash entries must be strings")
        hashes.append(item.strip().lower())
    return hashes


def iter_tokens(text: str) -> Iterable[str]:
    for line in text.splitlines():
        for token in line.replace("\t", " ").split(" "):
            token = token.strip()
            if token:
                yield token


def scan_files(files: Sequence[Path], blocked_hashes: Sequence[str]) -> List[Tuple[Path, str]]:
    blocked = set(h.lower() for h in blocked_hashes)
    findings: List[Tuple[Path, str]] = []
    for file_path in files:
        text = file_path.read_text(encoding="utf-8", errors="replace")
        for token in iter_tokens(text):
            digest = sha256_hex(token)
            if digest in blocked:
                findings.append((file_path, digest))
    return findings


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blocked-hash leak guard")
    parser.add_argument("--blocked", required=True, help="JSON file with blocked hashes")
    parser.add_argument("files", nargs="*", help="Files to scan")
    args = parser.parse_args(argv)

    try:
        blocked_hashes = load_blocked_hashes(Path(args.blocked))
        files = [Path(p) for p in args.files]
        findings = scan_files(files, blocked_hashes)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"entity_leak_guard: error: {exc}", file=sys.stderr)
        return EXIT_ERROR

    if findings:
        for file_path, digest in findings:
            print(f"entity_leak_guard: blocked token {digest} in {file_path}", file=sys.stderr)
        return EXIT_LEAK

    print(f"entity_leak_guard: clean ({len(files)} file(s) scanned)")
    return EXIT_CLEAN


if __name__ == "__main__":
    raise SystemExit(main())
