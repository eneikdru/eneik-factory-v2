#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked entity names against every scanned
artefact. The guard never loads, holds or prints a plaintext blocked name:
the only blocked-name material it reads is the digest list in
``docs/factory-2.0/blocked_hashes.json``.

Exit codes:
    0  clean tree, no blocked digest matched
    1  at least one blocked digest matched (leak detected)
    2  guard could not run (missing/invalid hash list, unreadable target)

Report format (stdout, one line per finding):
    LEAK <path>:<line> sha256:<hash-prefix>

Summary line (stdout, always last on success or detection):
    scanned <N> files, compared <M> hashes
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
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_HASH_FILE = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "src/main/resources",
)

# Token shape used to extract candidate names from an artefact. Kept
# deliberately broad so that code identifiers, prompt words, log fields and
# context-bundle keys all flow through the same single implementation.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

HASH_PREFIX_LEN = 12

# Binary / generated artefacts that cannot meaningfully carry a name token.
SKIP_SUFFIXES = frozenset(
    {
        ".png",
        ".jpg",
        ".jpeg",
        ".gif",
        ".ico",
        ".pdf",
        ".zip",
        ".gz",
        ".jar",
        ".class",
        ".woff",
        ".woff2",
        ".ttf",
    }
)
SKIP_DIR_NAMES = frozenset({".git", "node_modules", "target", "build", "dist", ".eneik"})


class GuardError(RuntimeError):
    """Raised when the guard cannot run at all (exit code 2)."""


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"LEAK {self.path}:{self.line} sha256:{self.hash_prefix}"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(hash_file: Path) -> Set[str]:
    """Load the blocked digest set. Never returns plaintext names."""
    if not hash_file.is_file():
        raise GuardError(f"blocked hash file not found: {hash_file}")
    try:
        raw = json.loads(hash_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardError(f"cannot read blocked hash file {hash_file}: {exc}") from exc

    if isinstance(raw, dict):
        # Accept either {"hashes": [...]} or {"blocked_hashes": [...]}.
        for key in ("hashes", "blocked_hashes", "sha256"):
            if key in raw and isinstance(raw[key], list):
                raw = raw[key]
                break
        else:
            raise GuardError(
                f"blocked hash file {hash_file} has no recognised hash list key"
            )

    if not isinstance(raw, list):
        raise GuardError(f"blocked hash file {hash_file} must contain a list of digests")

    hashes: Set[str] = set()
    for entry in raw:
        if isinstance(entry, str):
            candidate = entry
        elif isinstance(entry, dict):
            candidate = entry.get("sha256") or entry.get("hash")
            if not isinstance(candidate, str):
                raise GuardError(
                    f"blocked hash entry in {hash_file} lacks a sha256/hash field"
                )
        else:
            raise GuardError(f"unsupported blocked hash entry in {hash_file}: {entry!r}")
        candidate = candidate.strip().lower()
        if len(candidate) != 64 or any(c not in "0123456789abcdef" for c in candidate):
            raise GuardError(
                f"blocked hash entry in {hash_file} is not a 64-char hex digest"
            )
        hashes.add(candidate)

    if not hashes:
        raise GuardError(f"blocked hash file {hash_file} contains no digests")
    return hashes


def iter_target_files(targets: Sequence[str], root: Path) -> Iterator[Path]:
    for target in targets:
        path = (root / target) if not os.path.isabs(target) else Path(target)
        if path.is_file():
            yield path
            continue
        if not path.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(path):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
            for name in sorted(filenames):
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield candidate


def scan_file(path: Path, blocked: Set[str]) -> List[Finding]:
    findings: List[Finding] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError as exc:
        raise GuardError(f"cannot read target {path}: {exc}") from exc

    for lineno, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            token = match.group(0)
            digest = sha256_hex(token)
            if digest in blocked:
                findings.append(
                    Finding(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return findings


def run(targets: Sequence[str], hash_file: Path, root: Path) -> Tuple[List[Finding], int, int]:
    blocked = load_blocked_hashes(hash_file)
    findings: List[Finding] = []
    files_scanned = 0
    for path in iter_target_files(targets, root):
        files_scanned += 1
        findings.extend(scan_file(path, blocked))
    return findings, files_scanned, len(blocked)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: detects blocked names without holding them."
    )
    parser.add_argument(
        "--hash-file",
        default=str(DEFAULT_HASH_FILE),
        help="JSON file containing SHA-256 digests of blocked names",
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root against which relative targets are resolved",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        help="files or directories to scan (defaults to the standard surfaces)",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    targets = tuple(args.targets) if args.targets else DEFAULT_TARGETS
    root = Path(args.root).resolve()
    hash_file = Path(args.hash_file)
    if not hash_file.is_absolute():
        hash_file = root / hash_file

    try:
        findings, files_scanned, hashes_compared = run(targets, hash_file, root)
    except GuardError as exc:
        print(f"ERROR {exc}", file=sys.stderr)
        return 2

    for finding in findings:
        print(finding.render())
    print(f"scanned {files_scanned} files, compared {hashes_compared} hashes")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
