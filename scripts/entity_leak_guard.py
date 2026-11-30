#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact (code, prompts, logs, context bundles). The guard never holds or
prints a plaintext blocked name: it only ever reports the file path, the
line number and a short hash prefix of the match.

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
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12

# Surfaces covered by the single implementation. Each entry is a directory
# (relative to the repo root) plus the file extensions that are scanned there.
DEFAULT_SURFACES: Tuple[Tuple[str, Tuple[str, ...]], ...] = (
    ("src", (".java", ".kt", ".properties", ".json", ".yaml", ".yml", ".xml")),
    ("scripts", (".py", ".sh")),
    ("docs", (".md", ".json", ".yaml", ".yml", ".txt")),
    ("frontend/src", (".js", ".svelte", ".css", ".json")),
    ("prompts", (".md", ".txt", ".json", ".yaml", ".yml")),
    ("logs", (".log", ".txt", ".json")),
    ("context", (".md", ".txt", ".json", ".yaml", ".yml")),
)

# Directories that are never scanned (build output, VCS, dependencies).
SKIP_DIRS: Set[str] = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}

# A token is any run of non-whitespace, non-quote characters. We hash each
# candidate token and compare against the blocked hash set, so the guard
# never needs to know the plaintext name.
TOKEN_RE = re.compile(r"[^\s\"'`(){}\[\],;]+")


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


class GuardConfigError(Exception):
    """Raised when the blocked-hash configuration cannot be loaded."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load blocked SHA-256 hashes from a JSON file.

    Accepted shapes:
        {"blocked_hashes": ["<hex>", ...]}
        ["<hex>", ...]
    """
    if not path.is_file():
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError(
            f"blocked hash file {path} must be a JSON object or array"
        )

    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigError(
                f"blocked hash file {path} contains a non-string entry"
            )
        hashes.add(entry.strip().lower())
    return hashes


def iter_files(root: Path, surfaces: Sequence[Tuple[str, Tuple[str, ...]]]) -> Iterator[Path]:
    for rel_dir, extensions in surfaces:
        base = root / rel_dir
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                if any(name.endswith(ext) for ext in extensions):
                    yield Path(dirpath) / name


def scan_file(path: Path, blocked: Set[str]) -> Iterator[Finding]:
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Finding(
                    path=str(path),
                    line=lineno,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def run(root: Path, blocked_file: Path, surfaces: Sequence[Tuple[str, Tuple[str, ...]]]) -> int:
    blocked = load_blocked_hashes(blocked_file)
    if not blocked:
        print("entity_leak_guard: no blocked hashes configured; nothing to compare")
        return 0

    files_scanned = 0
    findings: List[Finding] = []
    for file_path in iter_files(root, surfaces):
        files_scanned += 1
        findings.extend(scan_file(file_path, blocked))

    if findings:
        for finding in findings:
            print(finding.render())
        print(
            f"entity_leak_guard: FAIL - {len(findings)} blocked hash match(es) "
            f"across {files_scanned} file(s) compared against {len(blocked)} hash(es)"
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_scanned} file(s) compared against "
        f"{len(blocked)} blocked hash(es); no matches"
    )
    return 0


def parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--blocked-hashes",
        default="docs/factory-2.0/blocked_hashes.json",
        help="path to the blocked SHA-256 hash file",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    root = Path(args.root).resolve()
    blocked_file = Path(args.blocked_hashes)
    if not blocked_file.is_absolute():
        blocked_file = root / blocked_file
    try:
        return run(root, blocked_file, DEFAULT_SURFACES)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: CONFIG ERROR - {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
