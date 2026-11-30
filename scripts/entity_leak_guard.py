#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds or prints a plaintext blocked name: the
manifest stores hashes only, and the report contains file path, line
number and a short hash prefix of the match.

Exit codes:
    0 - clean tree (no blocked hash found)
    1 - at least one blocked hash found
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

DEFAULT_MANIFEST = os.path.join(
    os.path.dirname(os.path.abspath(__file__)),
    "blocked_entity_hashes.json",
)

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Extensions are matched case-insensitively.
DEFAULT_EXTENSIONS: Tuple[str, ...] = (
    ".py", ".js", ".ts", ".svelte", ".java", ".kt", ".go", ".rs",
    ".rb", ".sh", ".sql", ".json", ".yaml", ".yml", ".toml", ".xml",
    ".md", ".txt", ".log", ".prompt", ".cfg", ".ini", ".properties",
)

DEFAULT_EXCLUDED_DIRS: Tuple[str, ...] = (
    ".git", ".eneik", "node_modules", "target", "build", "dist",
    "__pycache__", ".venv", "venv", ".mypy_cache", ".pytest_cache",
)

# A token is a maximal run of characters that can appear in an entity name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


def normalize(name: str) -> str:
    """Canonical form used for hashing: trimmed, case-folded."""
    return name.strip().casefold()


def hash_name(name: str) -> str:
    return hashlib.sha256(normalize(name).encode("utf-8")).hexdigest()


def load_blocked_hashes(manifest_path: str) -> List[str]:
    """Load blocked hashes from a JSON manifest.

    Accepted shapes:
        {"blocked_hashes": ["<hex>", ...]}
        ["<hex>", ...]
    """
    with open(manifest_path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    if isinstance(payload, dict):
        raw = payload.get("blocked_hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise ValueError("manifest must be a JSON object or array")

    hashes: List[str] = []
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("manifest entries must be strings")
        value = entry.strip().lower()
        if len(value) != 64 or any(c not in "0123456789abcdef" for c in value):
            raise ValueError("manifest entries must be 64-char hex SHA-256 digests")
        hashes.append(value)
    return hashes


def iter_files(
    roots: Sequence[str],
    extensions: Sequence[str],
    excluded_dirs: Sequence[str],
) -> Iterator[str]:
    excluded = {d.casefold() for d in excluded_dirs}
    allowed = {e.casefold() for e in extensions}

    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [
                d for d in dirnames if d.casefold() not in excluded
            ]
            for filename in filenames:
                if os.path.splitext(filename)[1].casefold() in allowed:
                    yield os.path.join(dirpath, filename)


def scan_file(path: str, blocked: Iterable[str]) -> Iterator[Finding]:
    blocked_set = set(blocked)
    if not blocked_set:
        return

    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for match in TOKEN_RE.finditer(line):
                    digest = hash_name(match.group(0))
                    if digest in blocked_set:
                        yield Finding(
                            path=path,
                            line=lineno,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
    except OSError as exc:
        print(f"entity_leak_guard: cannot read {path}: {exc.strerror}", file=sys.stderr)


def run(
    roots: Sequence[str],
    manifest_path: str,
    extensions: Sequence[str],
    excluded_dirs: Sequence[str],
) -> int:
    try:
        blocked = load_blocked_hashes(manifest_path)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: bad manifest: {exc}", file=sys.stderr)
        return 2

    files_scanned = 0
    findings: List[Finding] = []

    for path in iter_files(roots, extensions, excluded_dirs):
        files_scanned += 1
        findings.extend(scan_file(path, blocked))

    for finding in findings:
        print(finding.render())

    print(
        "entity_leak_guard: compared "
        f"{len(blocked)} hashes against {files_scanned} files; "
        f"{len(findings)} match(es)"
    )

    return 1 if findings else 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hash-only reporting).",
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--manifest",
        default=DEFAULT_MANIFEST,
        help="Path to the blocked-hash manifest (JSON).",
    )
    parser.add_argument(
        "--extensions",
        nargs="*",
        default=list(DEFAULT_EXTENSIONS),
        help="File extensions to scan.",
    )
    parser.add_argument(
        "--exclude-dirs",
        nargs="*",
        default=list(DEFAULT_EXCLUDED_DIRS),
        help="Directory names to skip.",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    roots = args.roots or ["."]
    return run(roots, args.manifest, args.extensions, args.exclude_dirs)


if __name__ == "__main__":
    sys.exit(main())
