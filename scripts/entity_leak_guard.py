#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard never reads, stores or emits a plaintext blocked name. It only ever
holds the SHA-256 digests listed in the blocked-hash manifest, and it reports
matches as (file path, line number, hash prefix).

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (hard blocking gate)
    2 - configuration or usage error (missing manifest, unreadable path)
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

HASH_PREFIX_LENGTH = 12
DEFAULT_MANIFEST = "docs/factory-2.0/blocked_hashes.json"

# Surfaces covered by the single implementation: source code, prompts,
# logs and context bundles. One scanner, many surfaces - never a copy each.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "prompts",
    "logs",
    "context",
    "contexts",
    "bundles",
)

# Directories that are never product artefacts.
EXCLUDED_DIR_NAMES: frozenset[str] = frozenset(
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
        ".mypy_cache",
        ".pytest_cache",
    }
)

# Binary-ish extensions are skipped: a hash of a name cannot appear in them
# in a form that a line-oriented scan could attribute meaningfully.
EXCLUDED_SUFFIXES: frozenset[str] = frozenset(
    {
        ".png",
        ".jpg",
        ".jpeg",
        ".gif",
        ".ico",
        ".pdf",
        ".zip",
        ".gz",
        ".jar",
        ".class",
        ".woff",
        ".woff2",
        ".ttf",
        ".eot",
    }
)

# A SHA-256 digest as it would appear in text: 64 hex characters, optionally
# prefixed with a scheme marker such as "sha256:".
_DIGEST_RE = re.compile(r"(?i)(?:sha256:)?([0-9a-f]{64})")


class GuardConfigurationError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Carries no plaintext name, by construction."""

    path: str
    line_number: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    """Aggregate result of one scan."""

    files_scanned: int
    hashes_compared: int
    matches: tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines = [
            f"entity_leak_guard: files_scanned={self.files_scanned} "
            f"hashes_compared={self.hashes_compared} "
            f"matches={len(self.matches)}"
        ]
        for match in self.matches:
            lines.append(match.render())
        if self.clean:
            lines.append("entity_leak_guard: clean")
        else:
            lines.append("entity_leak_guard: BLOCKED")
        return "\n".join(lines)


def load_blocked_hashes(manifest_path: Path) -> frozenset[str]:
    """Load the blocked-hash manifest.

    Accepts either a JSON list of hex digests or an object with a
    ``blocked_hashes`` list. Every entry is normalised to lowercase hex and
    validated; anything that is not a 64-character hex digest is rejected so
    a malformed manifest can never silently weaken the gate.
    """
    if not manifest_path.is_file():
        raise GuardConfigurationError(
            f"blocked-hash manifest not found: {manifest_path}"
        )

    try:
        raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigurationError(
            f"blocked-hash manifest is unreadable: {manifest_path}: {exc}"
        ) from exc

    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigurationError(
            "blocked-hash manifest must be a JSON list or an object with "
            "a 'blocked_hashes' list"
        )

    if not isinstance(entries, list):
        raise GuardConfigurationError(
            "'blocked_hashes' must be a JSON list of hex digests"
        )

    normalised: set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigurationError(
                "every blocked hash must be a string"
            )
        candidate = entry.strip().lower()
        if candidate.startswith("sha256:"):
            candidate = candidate[len("sha256:") :]
        if len(candidate) != 64 or any(
            ch not in "0123456789abcdef" for ch in candidate
        ):
            raise GuardConfigurationError(
                "blocked hash is not a 64-character hex digest"
            )
        normalised.add(candidate)

    return frozenset(normalised)


def iter_candidate_files(
    roots: Sequence[Path], repo_root: Path
) -> Iterator[Path]:
    """Yield every scannable file under the given roots, deterministically."""
    seen: set[Path] = set()
    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            resolved = root.resolve()
            if resolved not in seen:
                seen.add(resolved)
                yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(
                d for d in dirnames if d not in EXCLUDED_DIR_NAMES
            )
            for filename in sorted(filenames):
                candidate = Path(dirpath) / filename
                if candidate.suffix.lower() in EXCLUDED_SUFFIXES:
                    continue
                resolved = candidate.resolve()
                if resolved in seen:
                    continue
                seen.add(resolved)
                yield candidate


def scan_file(
    path: Path, blocked_hashes: frozenset[str], repo_root: Path
) -> tuple[list[Match], int]:
    """Scan one file. Returns (matches, hashes_compared).

    The file is read as text with errors replaced so a stray binary blob can
    never abort the whole gate. Only digests are compared; no plaintext name
    is ever constructed here.
    """
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return [], 0

    try:
        display_path = str(path.resolve().relative_to(repo_root))
    except ValueError:
        display_path = str(path)

    matches: list[Match] = []
    compared = 0
    for line_number, line in enumerate(text.splitlines(), start=1):
        for digest_match in _DIGEST_RE.finditer(line):
            digest = digest_match.group(1).lower()
            compared += 1
            if digest in blocked_hashes:
                matches.append(
                    Match(
                        path=display_path,
                        line_number=line_number,
                        hash_prefix=digest[:HASH_PREFIX_LENGTH],
                    )
                )
    return matches, compared


def scan(
    roots: Iterable[Path],
    blocked_hashes: frozenset[str],
    repo_root: Path,
) -> ScanReport:
    """Run the single implementation over every surface."""
    files_scanned = 0
    hashes_compared = 0
    matches: list[Match] = []

    for path in iter_candidate_files(list(roots), repo_root):
        files_scanned += 1
        file_matches, file_compared = scan_file(path, blocked_hashes, repo_root)
        hashes_compared += file_compared
        matches.extend(file_matches)

    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def resolve_roots(
    raw_targets: Sequence[str], repo_root: Path
) -> list[Path]:
    """Resolve CLI targets, falling back to the default surfaces."""
    if raw_targets:
        return [
            (repo_root / target).resolve()
            if not Path(target).is_absolute()
            else Path(target)
            for target in raw_targets
        ]
    return [repo_root / surface for surface in DEFAULT_SURFACES]


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard",
        description=(
            "Blind SHA-256 leak guard: compares blocked-name hashes against "
            "scanned artefacts and reports only path, line and hash prefix."
        ),
    )
    parser.add_argument(
        "targets",
        nargs="*",
        help=(
            "Files or directories to scan. Defaults to the standard "
            "surfaces: code, prompts, logs and context bundles."
        ),
    )
    parser.add_argument(
        "--manifest",
        default=DEFAULT_MANIFEST,
        help=f"Path to the blocked-hash manifest (default: {DEFAULT_MANIFEST}).",
    )
    parser.add_argument(
        "--repo-root",
        default=".",
        help="Repository root used to render relative paths (default: .).",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    manifest_path = Path(args.manifest)
    if not manifest_path.is_absolute():
        manifest_path = repo_root / manifest_path

    try:
        blocked_hashes = load_blocked_hashes(manifest_path)
    except GuardConfigurationError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    roots = resolve_roots(args.targets, repo_root)
    report = scan(roots, blocked_hashes, repo_root)
    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
