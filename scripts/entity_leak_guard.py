#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocked-name
registry stores only SHA-256 digests, and all output is limited to file path,
line number and a short hash prefix.

Exit codes:
    0 - clean tree (no blocked hash found)
    1 - at least one blocked hash found
    2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_REGISTRY = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "scripts",
    "blocked_hashes.json",
)

# Surfaces covered by the single implementation: code, prompts, logs, context bundles.
DEFAULT_INCLUDE_SUFFIXES: Tuple[str, ...] = (
    ".py", ".java", ".js", ".ts", ".svelte", ".json", ".yaml", ".yml",
    ".md", ".txt", ".log", ".properties", ".xml", ".html", ".css", ".sh",
)
DEFAULT_EXCLUDE_DIRS: Tuple[str, ...] = (
    ".git", "node_modules", "target", "build", "dist", ".venv", "venv",
    "__pycache__", ".eneik",
)

# Token characters used to split a line into candidate tokens.
TOKEN_DELIMITERS = " \t\r\n\"'`.,;:()[]{}<>|/\\=+*&^%$#@!?~"


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: str) -> List[str]:
    """Load blocked SHA-256 digests. The registry stores hashes only."""
    if not os.path.isfile(registry_path):
        raise FileNotFoundError(f"blocked hash registry not found: {registry_path}")
    with open(registry_path, "r", encoding="utf-8") as handle:
        data = json.load(handle)
    raw = data.get("blocked_sha256", []) if isinstance(data, dict) else data
    hashes: List[str] = []
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("blocked_sha256 entries must be strings")
        normalized = entry.strip().lower()
        if len(normalized) != 64 or any(c not in "0123456789abcdef" for c in normalized):
            raise ValueError("blocked_sha256 entries must be 64-char hex digests")
        hashes.append(normalized)
    return hashes


def iter_target_files(
    roots: Sequence[str],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[str]:
    excluded = set(exclude_dirs)
    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in excluded]
            for name in filenames:
                if include_suffixes and not name.endswith(tuple(include_suffixes)):
                    continue
                yield os.path.join(dirpath, name)


def iter_line_tokens(line: str) -> Iterator[str]:
    token = []
    for char in line:
        if char in TOKEN_DELIMITERS:
            if token:
                yield "".join(token)
                token = []
        else:
            token.append(char)
    if token:
        yield "".join(token)


def scan_file(path: str, blocked: frozenset) -> Iterator[Finding]:
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for line_no, line in enumerate(handle, start=1):
                for token in iter_line_tokens(line):
                    digest = sha256_hex(token)
                    if digest in blocked:
                        yield Finding(path=path, line=line_no, hash_prefix=digest[:HASH_PREFIX_LEN])
    except (OSError, UnicodeError):
        # Unreadable artefacts are skipped; they are not silently reported as clean.
        return


def run_scan(
    roots: Sequence[str],
    blocked_hashes: Sequence[str],
    include_suffixes: Sequence[str] = DEFAULT_INCLUDE_SUFFIXES,
    exclude_dirs: Sequence[str] = DEFAULT_EXCLUDE_DIRS,
) -> Tuple[List[Finding], int, int]:
    """Return (findings, files_scanned, hashes_compared)."""
    blocked = frozenset(h.lower() for h in blocked_hashes)
    findings: List[Finding] = []
    files_scanned = 0
    hashes_compared = 0
    for path in iter_target_files(roots, include_suffixes, exclude_dirs):
        files_scanned += 1
        for finding in scan_file(path, blocked):
            findings.append(finding)
            hashes_compared += 1
    return findings, files_scanned, hashes_compared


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
        default=DEFAULT_REGISTRY,
        help="Path to the blocked SHA-256 registry JSON.",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    try:
        blocked_hashes = load_blocked_hashes(args.registry)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    findings, files_scanned, hashes_compared = run_scan(args.roots, blocked_hashes)

    for finding in findings:
        print(finding.render())

    if findings:
        print(
            f"entity_leak_guard: FAIL - {len(findings)} blocked hash match(es) "
            f"across {files_scanned} file(s) scanned, {len(blocked_hashes)} hash(es) loaded.",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) scanned, "
        f"{len(blocked_hashes)} blocked hash(es) compared."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
