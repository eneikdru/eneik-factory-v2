#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds, prints or logs a plaintext blocked name:
it only ever knows hashes, and its report contains file path, line number
and a short hash prefix.

Exit codes:
  0 - clean tree, no blocked hash found
  1 - at least one blocked hash found (blocking gate)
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
from typing import Iterable, Iterator, List, Sequence, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKLIST = Path("tools/entity_leak_blocklist.json")

# Surfaces covered by the single implementation. Each entry is a directory
# (scanned recursively) or a file. Code, prompts, logs and context bundles
# are all covered here rather than by a copy of the scanner per surface.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "tools",
    "docs",
    "scripts",
    "prompts",
    "logs",
    "context",
    "context-bundles",
)

# Directories never descended into.
SKIP_DIRS = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
}

# Binary-ish extensions skipped: hashing their bytes is meaningless for a
# text-token leak and would produce noise.
SKIP_SUFFIXES = {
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

# A token is a maximal run of characters that can plausibly form an entity
# name. We hash each candidate token and each whitespace-delimited word so
# that both single-word and multi-word blocked names are matched.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]*")


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


class GuardConfigError(Exception):
    """Raised when the blocklist cannot be loaded or is malformed."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(blocklist_path: Path) -> List[str]:
    """Load blocked hashes from the blocklist file.

    The blocklist stores hashes only. If a plaintext entry is encountered it
    is hashed in memory and never echoed back, so the guard still never
    prints a plaintext name.
    """
    if not blocklist_path.is_file():
        raise GuardConfigError(f"blocklist not found: {blocklist_path}")
    try:
        raw = json.loads(blocklist_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocklist {blocklist_path}: {exc}") from exc

    entries: Iterable[str]
    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError("blocklist must be a list or an object with 'blocked_hashes'")

    hashes: List[str] = []
    for entry in entries:
        if not isinstance(entry, str) or not entry:
            continue
        lowered = entry.strip().lower()
        if re.fullmatch(r"[0-9a-f]{64}", lowered):
            hashes.append(lowered)
        else:
            # Plaintext entry: hash it, keep only the hash.
            hashes.append(sha256_hex(entry.strip()))
    return hashes


def iter_files(surfaces: Sequence[str], root: Path) -> Iterator[Path]:
    for surface in surfaces:
        candidate = (root / surface).resolve()
        if not candidate.exists():
            continue
        if candidate.is_file():
            yield candidate
            continue
        for dirpath, dirnames, filenames in os.walk(candidate):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                path = Path(dirpath) / name
                if path.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield path


def candidate_tokens(line: str) -> Iterator[str]:
    for match in TOKEN_RE.finditer(line):
        yield match.group(0)
    for word in line.split():
        stripped = word.strip(".,;:()[]{}\"'`")
        if stripped:
            yield stripped


def scan_file(path: Path, blocked: set[str], root: Path) -> Iterator[Finding]:
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return
    try:
        rel = str(path.relative_to(root))
    except ValueError:
        rel = str(path)
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in candidate_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Finding(path=rel, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])


def run(surfaces: Sequence[str], blocklist_path: Path, root: Path) -> Tuple[List[Finding], int, int]:
    blocked = set(load_blocked_hashes(blocklist_path))
    findings: List[Finding] = []
    files_scanned = 0
    for path in iter_files(surfaces, root):
        files_scanned += 1
        findings.extend(scan_file(path, blocked, root))
    return findings, files_scanned, len(blocked)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--root", default=".", help="repository root (default: .)")
    parser.add_argument("--blocklist", default=str(DEFAULT_BLOCKLIST), help="blocklist JSON path")
    parser.add_argument("--surface", action="append", default=None, help="surface to scan (repeatable)")
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    blocklist_path = Path(args.blocklist)
    if not blocklist_path.is_absolute():
        blocklist_path = root / blocklist_path
    surfaces = tuple(args.surface) if args.surface else DEFAULT_SURFACES

    try:
        findings, files_scanned, hashes_compared = run(surfaces, blocklist_path, root)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    for finding in findings:
        print(finding.render())

    if findings:
        print(
            f"entity_leak_guard: FAIL - {len(findings)} blocked hash match(es) "
            f"across {files_scanned} file(s), {hashes_compared} hash(es) compared",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) scanned, "
        f"{hashes_compared} hash(es) compared, 0 matches"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
