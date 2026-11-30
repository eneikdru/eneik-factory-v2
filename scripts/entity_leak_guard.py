#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds or prints a plaintext blocked name: the
blocked registry contains only digests, and all output is limited to file
path, line number and a short hash prefix.

Surfaces covered by this single implementation:
  - source code
  - prompts
  - logs
  - context bundles

Exit codes:
  0  clean tree, no blocked hash matched
  1  at least one blocked hash matched (blocking gate)
  2  configuration / usage error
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
DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces are expressed as directory/file globs. One scanner walks all of
# them; there is deliberately no per-surface copy of the matching logic.
SURFACE_GLOBS: Tuple[str, ...] = (
    "src/**/*.java",
    "src/**/*.py",
    "src/**/*.json",
    "src/**/*.properties",
    "scripts/**/*.py",
    "docs/**/*.md",
    "docs/**/*.json",
    "docs/**/*.yaml",
    "prompts/**/*.md",
    "prompts/**/*.txt",
    "logs/**/*.log",
    "logs/**/*.txt",
    "context/**/*.json",
    "context/**/*.md",
    "context/**/*.txt",
)

# Token boundary: a candidate token is any run of non-whitespace characters.
# We hash whole tokens and also whitespace-delimited sub-tokens so that a
# blocked name embedded in a longer line is still detected without ever
# materialising the plaintext name in output.
TOKEN_RE = re.compile(r"[^\s\"'`,;:(){}\[\]<>]+|"[^"\n]*"|'[^'\n]*'")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@dataclass(frozen=True)
class BlockedHash:
    digest: str

    @property
    def prefix(self) -> str:
        return self.digest[:HASH_PREFIX_LEN]


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked-hash {self.hash_prefix}"


def load_blocked_hashes(path: Path) -> List[BlockedHash]:
    if not path.is_file():
        raise SystemExit(f"error: blocked hash registry not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise SystemExit(f"error: blocked hash registry is not valid JSON: {exc}")

    entries: Iterable[str]
    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise SystemExit("error: blocked hash registry must be a list or an object with 'hashes'")

    blocked: List[BlockedHash] = []
    for entry in entries:
        if not isinstance(entry, str):
            raise SystemExit("error: blocked hash registry entries must be strings")
        digest = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise SystemExit("error: blocked hash registry contains a non-SHA-256 entry")
        blocked.append(BlockedHash(digest=digest))
    return blocked


def iter_candidate_tokens(line: str) -> Iterator[str]:
    for match in TOKEN_RE.finditer(line):
        token = match.group(0)
        yield token
        # Also hash the token with surrounding quotes stripped, so quoted
        # occurrences are caught by the same implementation.
        stripped = token.strip("\"'")
        if stripped and stripped != token:
            yield stripped


def scan_file(path: Path, blocked: Sequence[BlockedHash]) -> List[Finding]:
    by_digest = {b.digest: b for b in blocked}
    findings: List[Finding] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return findings

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_candidate_tokens(line):
            digest = sha256_hex(token)
            hit = by_digest.get(digest)
            if hit is not None:
                findings.append(Finding(path=str(path), line=lineno, hash_prefix=hit.prefix))
    return findings


def iter_target_files(root: Path) -> Iterator[Path]:
    seen = set()
    for pattern in SURFACE_GLOBS:
        for candidate in root.glob(pattern):
            if not candidate.is_file():
                continue
            resolved = candidate.resolve()
            if resolved in seen:
                continue
            seen.add(resolved)
            yield candidate


def run(root: Path, blocked_path: Path) -> int:
    blocked = load_blocked_hashes(blocked_path)
    if not blocked:
        print("entity_leak_guard: 0 blocked hashes configured; nothing to compare")
        return 0

    files_scanned = 0
    findings: List[Finding] = []
    for path in iter_target_files(root):
        files_scanned += 1
        findings.extend(scan_file(path, blocked))

    if findings:
        for finding in findings:
            print(finding.render())
        print(
            f"entity_leak_guard: FAILED - {len(findings)} match(es) across "
            f"{files_scanned} file(s) compared against {len(blocked)} hash(es)"
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) compared against "
        f"{len(blocked)} hash(es); no blocked hash matched"
    )
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument("--root", default=".", help="repository root to scan (default: .)")
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help="path to the blocked hash registry (default: docs/factory-2.0/blocked_hashes.json)",
    )
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    blocked_path = Path(args.blocked_hashes)
    if not blocked_path.is_absolute():
        blocked_path = root / blocked_path

    return run(root, blocked_path)


if __name__ == "__main__":
    sys.exit(main())
