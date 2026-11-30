#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact (source code, prompts, logs, context bundles). The guard never
holds, prints, or logs a plaintext blocked name: it only ever works with
hashes and file references.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash matched (blocking gate failure)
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

DEFAULT_HASH_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_REPORT_LIMIT = 200

# Surfaces that must all be covered by this single implementation.
DEFAULT_INCLUDE_DIRS: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend",
    "prompts",
    "logs",
    "context",
    "contexts",
    "bundles",
)
DEFAULT_INCLUDE_FILES: Tuple[str, ...] = (
    "README.md",
    "pom.xml",
)
DEFAULT_EXCLUDE_DIRS: Tuple[str, ...] = (
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
)

# A token is a maximal run of characters that can plausibly form a name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str


class GuardConfigError(RuntimeError):
    """Raised when the hash registry cannot be loaded safely."""


def _normalise_name(name: str) -> str:
    return name.strip().lower()


def hash_name(name: str) -> str:
    """Return the lowercase hex SHA-256 of a normalised blocked name."""
    return hashlib.sha256(_normalise_name(name).encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> Set[str]:
    """Load the set of blocked SHA-256 hashes from the registry file.

    The registry stores hashes only. If a plaintext ``names`` field is
    present it is hashed in-memory and immediately discarded; the plaintext
    is never returned, printed, or logged.
    """
    if not registry_path.is_file():
        raise GuardConfigError(
            f"blocked hash registry not found: {registry_path}"
        )
    try:
        raw = json.loads(registry_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(
            f"cannot read blocked hash registry {registry_path}: {exc}"
        ) from exc

    hashes: Set[str] = set()
    if isinstance(raw, dict):
        for value in raw.get("hashes", []):
            if isinstance(value, str) and value.strip():
                hashes.add(value.strip().lower())
        for value in raw.get("names", []):
            if isinstance(value, str) and value.strip():
                hashes.add(hash_name(value))
    elif isinstance(raw, list):
        for value in raw:
            if isinstance(value, str) and value.strip():
                hashes.add(value.strip().lower())
    else:
        raise GuardConfigError(
            f"unsupported blocked hash registry shape in {registry_path}"
        )

    if not hashes:
        raise GuardConfigError(
            f"blocked hash registry {registry_path} contains no hashes"
        )
    return hashes


def iter_target_files(
    root: Path,
    include_dirs: Sequence[str],
    include_files: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[Path]:
    """Yield every file that belongs to a scanned surface."""
    excluded = {d.lower() for d in exclude_dirs}
    seen: Set[Path] = set()

    for rel in include_files:
        candidate = root / rel
        if candidate.is_file() and candidate not in seen:
            seen.add(candidate)
            yield candidate

    for rel in include_dirs:
        base = root / rel
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [
                d for d in dirnames if d.lower() not in excluded
            ]
            for filename in filenames:
                candidate = Path(dirpath) / filename
                if candidate in seen:
                    continue
                seen.add(candidate)
                yield candidate


def scan_file(path: Path, blocked: Set[str]) -> List[Match]:
    """Scan one file for any token whose SHA-256 is blocked."""
    matches: List[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = hash_name(token)
            if digest in blocked:
                matches.append(
                    Match(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:12],
                    )
                )
    return matches


def scan_tree(
    root: Path,
    blocked: Set[str],
    include_dirs: Sequence[str],
    include_files: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Tuple[List[Match], int]:
    """Scan every target file. Returns (matches, files_compared)."""
    matches: List[Match] = []
    files_compared = 0
    for path in iter_target_files(
        root, include_dirs, include_files, exclude_dirs
    ):
        files_compared += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_compared


def _split_csv(value: str) -> List[str]:
    return [part.strip() for part in value.split(",") if part.strip()]


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Blind SHA-256 leak guard: compares blocked-name hashes "
            "against every scanned artefact."
        )
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_HASH_REGISTRY),
        help="path to the blocked hash registry JSON",
    )
    parser.add_argument(
        "--include-dirs",
        default=",".join(DEFAULT_INCLUDE_DIRS),
        help="comma-separated directories to scan",
    )
    parser.add_argument(
        "--include-files",
        default=",".join(DEFAULT_INCLUDE_FILES),
        help="comma-separated individual files to scan",
    )
    parser.add_argument(
        "--exclude-dirs",
        default=",".join(DEFAULT_EXCLUDE_DIRS),
        help="comma-separated directory names to skip",
    )
    parser.add_argument(
        "--report-limit",
        type=int,
        default=DEFAULT_REPORT_LIMIT,
        help="maximum number of matches to print",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    root = Path(args.root).resolve()
    registry = Path(args.registry)
    if not registry.is_absolute():
        registry = root / registry

    try:
        blocked = load_blocked_hashes(registry)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    matches, files_compared = scan_tree(
        root=root,
        blocked=blocked,
        include_dirs=_split_csv(args.include_dirs),
        include_files=_split_csv(args.include_files),
        exclude_dirs=_split_csv(args.exclude_dirs),
    )

    if not matches:
        print(
            "entity_leak_guard: clean - "
            f"{files_compared} files compared against "
            f"{len(blocked)} blocked hashes"
        )
        return 0

    print(
        "entity_leak_guard: BLOCKED - "
        f"{len(matches)} match(es) across {files_compared} files "
        f"against {len(blocked)} blocked hashes",
        file=sys.stderr,
    )
    for match in matches[: max(args.report_limit, 0)]:
        print(
            f"  {match.path}:{match.line} sha256:{match.hash_prefix}",
            file=sys.stderr,
        )
    if len(matches) > args.report_limit:
        print(
            f"  ... {len(matches) - args.report_limit} more match(es) suppressed",
            file=sys.stderr,
        )
    return 1


if __name__ == "__main__":
    sys.exit(main())
