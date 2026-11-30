#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Scans repository artifacts for blocked entity names without ever storing
those names in plaintext. The blocklist holds only salted SHA-256 digests;
the scanner tokenizes candidate identifiers from each file, hashes them with
the same salt, and compares digests. The guard therefore cannot become the
leak it is meant to prevent.

Exit codes:
  0  clean scan
  1  one or more blocked tokens found
  2  invalid invocation / missing scan target (fails loudly)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, Sequence

DEFAULT_SALT = "eneik-entity-leak-guard-v1"

# Only salted SHA-256 digests live here. Never add plaintext names.
# Digests are produced by: sha256(salt + "\x00" + normalized_token).hexdigest()
BLOCKED_DIGESTS: frozenset[str] = frozenset()

TOKEN_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]{2,}")
SKIP_DIRS = {".git", "node_modules", "target", "build", "dist", ".venv", "__pycache__"}
SKIP_SUFFIXES = {".png", ".jpg", ".jpeg", ".gif", ".ico", ".pdf", ".zip", ".jar", ".class"}


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    digest: str


def normalize(token: str) -> str:
    return token.strip().lower()


def digest_token(token: str, salt: str) -> str:
    payload = f"{salt}\x00{normalize(token)}".encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def iter_files(root: Path) -> Iterator[Path]:
    if root.is_file():
        yield root
        return
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            candidate = Path(dirpath) / name
            if candidate.suffix.lower() in SKIP_SUFFIXES:
                continue
            yield candidate


def scan_file(path: Path, blocked: frozenset[str], salt: str) -> Iterator[Finding]:
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return
    for lineno, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            digest = digest_token(match.group(0), salt)
            if digest in blocked:
                yield Finding(path=str(path), line=lineno, digest=digest)


def scan_targets(targets: Sequence[Path], blocked: frozenset[str], salt: str) -> tuple[list[Finding], int]:
    findings: list[Finding] = []
    scanned = 0
    for target in targets:
        if not target.exists():
            raise FileNotFoundError(f"scan target does not exist: {target}")
        for file_path in iter_files(target):
            scanned += 1
            findings.extend(scan_file(file_path, blocked, salt))
    return findings, scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("targets", nargs="+", help="Files or directories to scan")
    parser.add_argument("--salt", default=os.environ.get("ENTITY_LEAK_GUARD_SALT", DEFAULT_SALT))
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    targets = [Path(t) for t in args.targets]
    try:
        findings, scanned = scan_targets(targets, BLOCKED_DIGESTS, args.salt)
    except FileNotFoundError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    if findings:
        for finding in findings:
            print(f"LEAK {finding.path}:{finding.line} digest={finding.digest}", file=sys.stderr)
        print(f"FAILED: {len(findings)} blocked token(s) across {scanned} artifact(s)", file=sys.stderr)
        return 1

    print(f"OK: scanned {scanned} artifact(s); no blocked tokens found")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
