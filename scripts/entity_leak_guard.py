#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds, prints or logs a plaintext blocked name:
the registry stores only hex digests, and every report line contains only
the file path, the line number and a short hash prefix of the match.

Exit codes:
    0  clean tree, no blocked hash found
    1  at least one blocked hash found (blocking gate)
    2  usage or configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Tuple

DEFAULT_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_TARGETS = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
    "contexts",
    "context-bundles",
)

# Files larger than this are skipped rather than streamed into memory.
MAX_FILE_BYTES = 8 * 1024 * 1024

# Binary-ish suffixes that never carry a text token worth scanning.
SKIP_SUFFIXES = {
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".pdf",
    ".zip", ".gz", ".tar", ".jar", ".class", ".so", ".dll", ".exe",
    ".woff", ".woff2", ".ttf", ".eot", ".mp4", ".mp3",
}

# Directories that are never product surfaces.
SKIP_DIRS = {".git", "node_modules", "target", "build", "dist", ".venv", "__pycache__"}

# A token is a run of word characters, hyphens, dots or underscores.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-]{3,}")

HASH_PREFIX_LEN = 12


class RegistryError(RuntimeError):
    """Raised when the blocked-hash registry is missing or malformed."""


def sha256_hex(token: str) -> str:
    """Return the lowercase hex SHA-256 digest of a token."""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> List[str]:
    """Load blocked SHA-256 hex digests from the registry file.

    The registry is a JSON object of the shape::

        {"blocked_hashes": ["<64 hex chars>", ...]}

    Only digests are accepted. A plaintext-looking entry is rejected so the
    registry can never become a plaintext leak vector.
    """
    if not registry_path.is_file():
        raise RegistryError(f"blocked-hash registry not found: {registry_path}")
    try:
        payload = json.loads(registry_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise RegistryError(f"cannot read blocked-hash registry: {exc}") from exc

    raw = payload.get("blocked_hashes") if isinstance(payload, dict) else None
    if not isinstance(raw, list):
        raise RegistryError("blocked-hash registry must contain a 'blocked_hashes' list")

    digests: List[str] = []
    for entry in raw:
        if not isinstance(entry, str) or not re.fullmatch(r"[0-9a-f]{64}", entry):
            raise RegistryError(
                "blocked-hash registry entries must be 64-char lowercase hex digests"
            )
        digests.append(entry)
    return digests


def iter_target_files(targets: Sequence[str]) -> Iterator[Path]:
    """Yield every scannable file under the given targets."""
    for target in targets:
        root = Path(target)
        if root.is_file():
            yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for name in sorted(filenames):
                path = Path(dirpath) / name
                if path.suffix.lower() in SKIP_SUFFIXES:
                    continue
                yield path


def scan_file(path: Path, blocked: frozenset) -> Iterator[Tuple[int, str]]:
    """Yield (line_number, hash_prefix) for every blocked token in a file."""
    try:
        if path.stat().st_size > MAX_FILE_BYTES:
            return
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return

    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield line_number, digest[:HASH_PREFIX_LEN]


def run(targets: Sequence[str], registry_path: Path) -> int:
    """Scan targets and report matches. Returns the process exit code."""
    try:
        blocked = frozenset(load_blocked_hashes(registry_path))
    except RegistryError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return 2

    files_scanned = 0
    matches = 0
    for path in iter_target_files(targets):
        files_scanned += 1
        for line_number, prefix in scan_file(path, blocked):
            matches += 1
            print(f"LEAK {path}:{line_number} sha256:{prefix}")

    if matches:
        print(
            f"entity_leak_guard: {matches} blocked hash match(es) across "
            f"{files_scanned} file(s); compared {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: clean; compared {len(blocked)} hash(es) across "
        f"{files_scanned} file(s)"
    )
    return 0


def parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and paths only."
    )
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_REGISTRY),
        help="path to the blocked-hash registry JSON file",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        default=list(DEFAULT_TARGETS),
        help="files or directories to scan (default: code, prompts, logs, context bundles)",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    return run(args.targets, Path(args.registry))


if __name__ == "__main__":
    sys.exit(main())
