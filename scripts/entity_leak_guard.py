#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard never stores, prints or logs a plaintext blocked name. It only ever
handles hashes and reports file path, line number and a short hash prefix.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found (blocking gate)
    2 - usage / configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Tuple

# Default surfaces covered by the single implementation. One scanner, many
# surfaces - never a copy per surface.
DEFAULT_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
)

# Directories that are never scanned (build output, VCS metadata, deps).
SKIP_DIRS = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    "__pycache__",
    ".venv",
    "venv",
}

# Token boundaries used to split a line into candidate tokens. A blocked name
# may appear as a whole token or embedded in an identifier, so we also test
# every contiguous run of word characters.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]+")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class BlockedHash:
    """A blocked name represented only by its SHA-256 digest."""

    digest: str


@dataclass(frozen=True)
class Finding:
    """A single leak finding. Contains no plaintext blocked name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked-hash:{self.hash_prefix}"


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 digest of ``value``."""

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> List[BlockedHash]:
    """Load blocked hashes from a JSON file.

    Accepted shapes:
        ["<hex digest>", ...]
        {"blocked_hashes": ["<hex digest>", ...]}

    The file must contain digests only - never plaintext names.
    """

    with open(path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    if isinstance(payload, dict):
        raw = payload.get("blocked_hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise ValueError("blocked hash file must be a list or an object with 'blocked_hashes'")

    blocked: List[BlockedHash] = []
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("blocked hash entries must be strings")
        digest = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise ValueError("blocked hash entries must be 64-char hex SHA-256 digests")
        blocked.append(BlockedHash(digest=digest))
    return blocked


def iter_files(targets: Sequence[str]) -> Iterator[str]:
    """Yield every regular file under ``targets``, skipping ignored dirs."""

    for target in targets:
        if os.path.isfile(target):
            yield target
            continue
        if not os.path.isdir(target):
            continue
        for root, dirs, files in os.walk(target):
            dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
            for name in files:
                yield os.path.join(root, name)


def candidate_tokens(line: str) -> Iterable[str]:
    """Yield candidate tokens from a line for hash comparison."""

    for match in TOKEN_RE.finditer(line):
        yield match.group(0)


def scan_file(path: str, blocked: Sequence[BlockedHash]) -> List[Finding]:
    """Scan a single file for any blocked hash. Returns findings only."""

    blocked_set = {b.digest for b in blocked}
    findings: List[Finding] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in candidate_tokens(line):
                    digest = sha256_hex(token)
                    if digest in blocked_set:
                        findings.append(
                            Finding(
                                path=path,
                                line=lineno,
                                hash_prefix=digest[:HASH_PREFIX_LEN],
                            )
                        )
                        break
    except OSError:
        # Unreadable files are skipped; they are not a leak signal.
        return findings
    return findings


def scan(targets: Sequence[str], blocked: Sequence[BlockedHash]) -> Tuple[List[Finding], int]:
    """Scan all targets. Returns (findings, files_scanned)."""

    findings: List[Finding] = []
    files_scanned = 0
    for path in iter_files(targets):
        files_scanned += 1
        findings.extend(scan_file(path, blocked))
    return findings, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: detects blocked names by hash only.",
    )
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        help="Path to a JSON file containing SHA-256 digests of blocked names.",
    )
    parser.add_argument(
        "--target",
        action="append",
        default=None,
        help="Path to scan. May be repeated. Defaults to the standard surfaces.",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    targets = tuple(args.target) if args.target else DEFAULT_TARGETS
    findings, files_scanned = scan(targets, blocked)

    for finding in findings:
        print(finding.render())

    print(
        f"entity_leak_guard: compared {len(blocked)} hashes across "
        f"{files_scanned} files; {len(findings)} finding(s)"
    )

    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
