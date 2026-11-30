#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: it only ever
loads pre-computed hashes and reports file path, line number and a hash
prefix of the match.

Exit codes:
  0 - clean tree, no blocked hash found
  1 - at least one blocked hash found (blocking)
  2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_HASHES_FILE = "docs/factory-2.0/blocked_hashes.json"
DEFAULT_TARGETS = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "logs",
    "context-bundles",
)
SKIP_DIR_NAMES = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}
TEXT_SUFFIXES = {
    ".java",
    ".py",
    ".js",
    ".svelte",
    ".json",
    ".yaml",
    ".yml",
    ".md",
    ".txt",
    ".log",
    ".properties",
    ".sql",
    ".html",
    ".css",
    ".xml",
    ".sh",
}


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked-hash {self.hash_prefix}"


class GuardConfigError(Exception):
    """Raised when the guard cannot be configured safely."""


def load_blocked_hashes(path: str) -> Set[str]:
    """Load pre-computed SHA-256 hex digests. Never accepts plaintext names."""
    if not os.path.isfile(path):
        raise GuardConfigError(f"blocked hashes file not found: {path}")
    with open(path, "r", encoding="utf-8") as handle:
        try:
            payload = json.load(handle)
        except json.JSONDecodeError as exc:
            raise GuardConfigError(f"invalid JSON in {path}: {exc}") from exc

    raw: Iterable[object]
    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError(f"unsupported structure in {path}")

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError(f"non-string hash entry in {path}")
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError(
                f"entry in {path} is not a SHA-256 hex digest; refusing to load"
            )
        hashes.add(digest)
    return hashes


def iter_files(targets: Sequence[str]) -> Iterator[str]:
    for target in targets:
        if os.path.isfile(target):
            yield target
            continue
        if not os.path.isdir(target):
            continue
        for root, dirs, files in os.walk(target):
            dirs[:] = [d for d in dirs if d not in SKIP_DIR_NAMES]
            for name in files:
                path = os.path.join(root, name)
                suffix = os.path.splitext(name)[1].lower()
                if suffix in TEXT_SUFFIXES:
                    yield path


def iter_tokens(path: str) -> Iterator[Tuple[int, str]]:
    """Yield (line_number, token) for every whitespace-delimited token."""
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in line.split():
                    stripped = token.strip("\"'`,;:()[]{}<>")
                    if stripped:
                        yield lineno, stripped
    except OSError:
        return


def scan(targets: Sequence[str], blocked: Set[str]) -> Tuple[List[Finding], int, int]:
    findings: List[Finding] = []
    files_scanned = 0
    hashes_compared = 0
    for path in iter_files(targets):
        files_scanned += 1
        for lineno, token in iter_tokens(path):
            digest = hashlib.sha256(token.encode("utf-8")).hexdigest()
            hashes_compared += 1
            if digest in blocked:
                findings.append(
                    Finding(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
                )
    return findings, files_scanned, hashes_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (reports hashes only, never plaintext)."
    )
    parser.add_argument(
        "--hashes",
        default=DEFAULT_HASHES_FILE,
        help="JSON file containing pre-computed SHA-256 digests of blocked names",
    )
    parser.add_argument(
        "--target",
        action="append",
        dest="targets",
        help="File or directory to scan (repeatable); defaults cover code, prompts, logs and context bundles",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    targets = tuple(args.targets) if args.targets else DEFAULT_TARGETS
    try:
        blocked = load_blocked_hashes(args.hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    findings, files_scanned, hashes_compared = scan(targets, blocked)

    for finding in findings:
        print(finding.render())

    if findings:
        print(
            f"entity_leak_guard: FAILED - {len(findings)} blocked hash match(es) "
            f"across {files_scanned} file(s), {hashes_compared} hash(es) compared",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) scanned, "
        f"{hashes_compared} hash(es) compared against {len(blocked)} blocked hash(es)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
