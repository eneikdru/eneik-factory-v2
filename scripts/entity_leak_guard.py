#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked entity names against every token found in
the scanned artefacts (code, prompts, logs, context bundles). The guard never
holds or prints a plaintext blocked name: the registry stores digests only and
all output is restricted to file path, line number and hash prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched
    2 - configuration or usage error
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

DEFAULT_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation: source code, prompts, logs and
# context bundles. Extensions are matched case-insensitively.
SCAN_EXTENSIONS = frozenset(
    {
        ".py",
        ".java",
        ".kt",
        ".js",
        ".jsx",
        ".ts",
        ".tsx",
        ".svelte",
        ".json",
        ".yaml",
        ".yml",
        ".md",
        ".txt",
        ".log",
        ".prompt",
        ".properties",
        ".xml",
        ".sql",
        ".sh",
        ".html",
        ".css",
    }
)

# Directories that never carry product artefacts worth scanning.
SKIP_DIRS = frozenset(
    {
        ".git",
        ".eneik",
        "node_modules",
        "target",
        "build",
        "dist",
        ".venv",
        "venv",
        "__pycache__",
        ".idea",
        ".gradle",
    }
)

# A token is a maximal run of identifier-ish characters. Blocked names are
# matched as whole tokens so that a substring of an unrelated identifier does
# not raise a false positive.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]*")


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Carries no plaintext name by construction."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}:{self.hash_prefix}"


class GuardConfigError(RuntimeError):
    """Raised when the blocked-hash registry is missing or malformed."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> frozenset[str]:
    """Load lowercase hex SHA-256 digests from the registry file."""

    if not registry_path.is_file():
        raise GuardConfigError(f"blocked hash registry not found: {registry_path}")
    try:
        payload = json.loads(registry_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"blocked hash registry is not valid JSON: {exc}") from exc

    raw_hashes = payload.get("hashes") if isinstance(payload, dict) else None
    if not isinstance(raw_hashes, list):
        raise GuardConfigError("blocked hash registry must contain a 'hashes' list")

    digests: set[str] = set()
    for entry in raw_hashes:
        if not isinstance(entry, str):
            raise GuardConfigError("every blocked hash entry must be a string")
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError("every blocked hash entry must be a 64-char hex SHA-256 digest")
        digests.add(digest)
    return frozenset(digests)


def iter_scan_files(roots: Sequence[Path]) -> Iterator[Path]:
    """Yield every artefact file under the given roots, skipping noise dirs."""

    for root in roots:
        if root.is_file():
            yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for name in sorted(filenames):
                candidate = Path(dirpath) / name
                if candidate.suffix.lower() in SCAN_EXTENSIONS:
                    yield candidate


def scan_file(path: Path, blocked: frozenset[str]) -> Iterator[Match]:
    """Yield matches for one file. Reads bytes and decodes leniently."""

    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return
    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(path=str(path), line=line_no, hash_prefix=digest[:DEFAULT_HASH_PREFIX_LEN])


def scan(roots: Sequence[Path], blocked: frozenset[str]) -> tuple[list[Match], int]:
    """Scan all roots. Returns (matches, files_scanned)."""

    matches: list[Match] = []
    files_scanned = 0
    for file_path in iter_scan_files(roots):
        files_scanned += 1
        matches.extend(scan_file(file_path, blocked))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and file references only."
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_REGISTRY),
        help=f"Path to the blocked-hash registry (default: {DEFAULT_REGISTRY}).",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    try:
        blocked = load_blocked_hashes(Path(args.registry))
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    roots = [Path(r) for r in args.roots]
    matches, files_scanned = scan(roots, blocked)

    for match in matches:
        print(match.render())

    if matches:
        print(
            f"entity_leak_guard: FAILED - {len(matches)} blocked hash match(es) "
            f"across {files_scanned} file(s) compared against {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) compared against "
        f"{len(blocked)} blocked hash(es), no matches"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
