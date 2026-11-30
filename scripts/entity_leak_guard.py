#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact
(code, prompts, logs, context bundles) using a single implementation.

The guard never holds or prints a plaintext blocked name: the registry
contains only SHA-256 digests, and all output is limited to file path,
line number and a short hash prefix of the match.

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
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_REGISTRY = Path("scripts/blocked_hashes.json")
DEFAULT_TARGETS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
    "contexts",
    "context-bundles",
)

# Token boundaries: split on anything that is not a word character, dot, dash
# or slash so that identifiers, dotted names and path-like names are captured.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-/]+")

# Files larger than this are skipped to keep the scan bounded.
MAX_FILE_BYTES = 8 * 1024 * 1024

# Directories that are never scanned.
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

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash match. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 digest of a UTF-8 string."""
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> List[str]:
    """Load blocked SHA-256 digests from the registry file.

    The registry is a JSON object of the form::

        {"blocked_sha256": ["<64 hex chars>", ...]}

    Only digests are accepted; any entry that is not a 64-character hex
    string is rejected so a plaintext name can never be smuggled in.
    """
    if not registry_path.is_file():
        raise SystemExit(
            f"error: blocked-hash registry not found: {registry_path}"
        )
    try:
        payload = json.loads(registry_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise SystemExit(f"error: invalid registry JSON: {exc}") from exc

    entries = payload.get("blocked_sha256") if isinstance(payload, dict) else None
    if not isinstance(entries, list):
        raise SystemExit(
            "error: registry must contain a 'blocked_sha256' list"
        )

    digests: List[str] = []
    for entry in entries:
        if not isinstance(entry, str) or not re.fullmatch(r"[0-9a-f]{64}", entry):
            raise SystemExit(
                "error: registry entries must be 64-character lowercase hex "
                "SHA-256 digests; plaintext names are not permitted"
            )
        digests.append(entry)
    return digests


def iter_files(targets: Sequence[Path]) -> Iterator[Path]:
    """Yield every regular file under the given targets, skipping noise."""
    for target in targets:
        if not target.exists():
            continue
        if target.is_file():
            yield target
            continue
        for root, dirnames, filenames in os.walk(target):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                yield Path(root) / name


def iter_tokens(line: str) -> Iterator[str]:
    """Yield candidate tokens from a single line of text."""
    for raw in TOKEN_RE.findall(line):
        token = raw.strip(".-/")
        if not token:
            continue
        yield token
        # Also consider the last dotted segment so that a blocked name
        # embedded in a fully-qualified identifier is still detected.
        if "." in token:
            tail = token.rsplit(".", 1)[-1]
            if tail and tail != token:
                yield tail


def scan_file(path: Path, blocked: frozenset) -> Iterator[Match]:
    """Scan a single file and yield matches for blocked hashes."""
    try:
        if path.stat().st_size > MAX_FILE_BYTES:
            return
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(
                    path=str(path),
                    line=lineno,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(targets: Iterable[Path], blocked: frozenset) -> Tuple[List[Match], int]:
    """Scan all targets with the single shared implementation."""
    matches: List[Match] = []
    files_scanned = 0
    for path in iter_files(list(targets)):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Blind SHA-256 leak guard: compares blocked-name hashes against "
            "scanned artefacts without ever holding or printing a name."
        )
    )
    parser.add_argument(
        "--registry",
        type=Path,
        default=DEFAULT_REGISTRY,
        help=f"path to the blocked-hash registry (default: {DEFAULT_REGISTRY})",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        type=Path,
        help="files or directories to scan (default: standard surfaces)",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    blocked_list = load_blocked_hashes(args.registry)
    blocked = frozenset(blocked_list)

    targets = list(args.targets) if args.targets else [Path(t) for t in DEFAULT_TARGETS]
    matches, files_scanned = scan(targets, blocked)

    for match in matches:
        print(match.render())

    if matches:
        print(
            f"FAIL: {len(matches)} blocked hash match(es) across "
            f"{files_scanned} file(s); compared against {len(blocked)} hash(es)"
        )
        return 1

    print(
        f"OK: scanned {files_scanned} file(s); compared against "
        f"{len(blocked)} blocked hash(es); no matches"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
