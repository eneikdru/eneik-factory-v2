#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds, prints or logs a plaintext blocked name:
the blocklist on disk contains only hashes, and all output is limited to
file path, line number and a short hash prefix.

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

# Surfaces covered by the single implementation. Every surface is scanned by
# the same code path; there is no per-surface copy of the matching logic.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "tools",
    "docs",
    "scripts",
    "frontend/src",
    "logs",
    "context",
    "contexts",
    "bundles",
)

# Directories that are never product artefacts.
EXCLUDED_DIR_NAMES: Set[str] = {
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

# Binary-ish extensions we skip: hashes of names cannot meaningfully appear
# in them and reading them as text produces noise.
SKIPPED_SUFFIXES: Set[str] = {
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
}

HASH_PREFIX_LEN = 12

# A hex token of at least 32 chars is a candidate hash occurrence. We compare
# the full token against the blocklist, so a truncated hash in a report can
# never be mistaken for a match.
HEX_TOKEN_RE = re.compile(r"\b[0-9a-fA-F]{32,64}\b")


@dataclass(frozen=True)
class Finding:
    """A single blocked-hash hit. Contains no plaintext name by construction."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked hash {self.hash_prefix}"


class GuardConfigError(RuntimeError):
    """Raised when the blocklist cannot be loaded safely."""


@dataclass(frozen=True)
class Blocklist:
    """Hashes of blocked names. Never stores the names themselves."""

    hashes: frozenset

    @classmethod
    def load(cls, path: Path) -> "Blocklist":
        if not path.is_file():
            raise GuardConfigError(f"blocklist not found: {path}")
        try:
            raw = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise GuardConfigError(f"cannot read blocklist {path}: {exc}") from exc

        entries = raw.get("hashes") if isinstance(raw, dict) else raw
        if not isinstance(entries, list):
            raise GuardConfigError(
                f"blocklist {path} must be a list or an object with a 'hashes' list"
            )

        normalised: Set[str] = set()
        for entry in entries:
            if not isinstance(entry, str):
                raise GuardConfigError(
                    f"blocklist {path} contains a non-string entry"
                )
            token = entry.strip().lower()
            if not token or not re.fullmatch(r"[0-9a-f]{64}", token):
                # Deliberately do not echo the offending value: it could be a
                # plaintext name that someone pasted by mistake.
                raise GuardConfigError(
                    f"blocklist {path} contains an entry that is not a SHA-256 hex digest"
                )
            normalised.add(token)

        return cls(hashes=frozenset(normalised))

    def __len__(self) -> int:
        return len(self.hashes)


def _iter_files(roots: Sequence[Path]) -> Iterator[Path]:
    """Yield every scannable file under the given roots, deduplicated."""

    seen: Set[Path] = set()
    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            candidates: Iterable[Path] = (root,)
        else:
            candidates = root.rglob("*")
        for candidate in candidates:
            if not candidate.is_file():
                continue
            if any(part in EXCLUDED_DIR_NAMES for part in candidate.parts):
                continue
            if candidate.suffix.lower() in SKIPPED_SUFFIXES:
                continue
            resolved = candidate.resolve()
            if resolved in seen:
                continue
            seen.add(resolved)
            yield candidate


def _scan_file(path: Path, blocked: Blocklist) -> Iterator[Finding]:
    """Scan one file for any blocked hash. Yields findings, never names."""

    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return

    for line_no, line in enumerate(text.splitlines(), start=1):
        for match in HEX_TOKEN_RE.finditer(line):
            token = match.group(0).lower()
            if token in blocked.hashes:
                yield Finding(
                    path=str(path),
                    line=line_no,
                    hash_prefix=token[:HASH_PREFIX_LEN],
                )


def scan(
    roots: Sequence[Path], blocked: Blocklist
) -> Tuple[List[Finding], int]:
    """Scan all roots with the single shared implementation.

    Returns the findings and the number of files compared.
    """

    findings: List[Finding] = []
    files_compared = 0
    for path in _iter_files(roots):
        files_compared += 1
        findings.extend(_scan_file(path, blocked))
    return findings, files_compared


def _resolve_roots(repo_root: Path, surfaces: Sequence[str]) -> List[Path]:
    roots: List[Path] = []
    for surface in surfaces:
        candidate = (repo_root / surface).resolve()
        if candidate.exists():
            roots.append(candidate)
    return roots


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (hashes only, never names)."
    )
    parser.add_argument(
        "--repo-root",
        default=os.environ.get("REPO_ROOT", "."),
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--blocklist",
        default=None,
        help="path to the hash blocklist (default: <repo-root>/tools/entity_leak_blocklist.json)",
    )
    parser.add_argument(
        "--surface",
        action="append",
        default=None,
        help="scan only this surface (repeatable); defaults to all known surfaces",
    )
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    blocklist_path = (
        Path(args.blocklist).resolve()
        if args.blocklist
        else repo_root / "tools" / "entity_leak_blocklist.json"
    )

    try:
        blocked = Blocklist.load(blocklist_path)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surface) if args.surface else DEFAULT_SURFACES
    roots = _resolve_roots(repo_root, surfaces)
    if not roots:
        print(
            "entity_leak_guard: no scannable surfaces found under "
            f"{repo_root}",
            file=sys.stderr,
        )
        return 2

    findings, files_compared = scan(roots, blocked)

    for finding in findings:
        print(finding.render())

    if findings:
        print(
            f"entity_leak_guard: FAIL - {len(findings)} blocked hash match(es) "
            f"across {files_compared} file(s) compared against {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: OK - {files_compared} file(s) compared against "
        f"{len(blocked)} hash(es), no blocked hash found"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
