#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
blocked name.

The guard never receives plaintext blocked names. It only reads a file of
SHA-256 hex digests (``docs/factory-2.0/blocked_hashes.json``) and compares
them against the digests of the tokens found in the scanned surfaces.

Reported output contains only: file path, line number and hash prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (hard blocking gate)
    2 - usage / configuration error (missing hash file, bad JSON, ...)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

# Token shape used to slice candidate names out of an artefact. We deliberately
# keep this broad: identifiers, dotted names, dashed names and quoted strings.
_TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

# Surfaces covered by the single implementation. One scanner, many surfaces.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "src/main/resources",
)

# Directories that are never product artefacts.
_SKIP_DIRS: Set[str] = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    "__pycache__",
    ".venv",
    "venv",
}

# Binary-ish extensions we do not attempt to tokenize.
_SKIP_EXT: Set[str] = {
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

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext token."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked hash {self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Sequence[Match]

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines: List[str] = []
        for match in self.matches:
            lines.append(match.render())
        if self.clean:
            lines.append(
                "entity_leak_guard: clean "
                f"({self.files_scanned} files scanned, "
                f"{self.hashes_compared} hashes compared)"
            )
        else:
            lines.append(
                "entity_leak_guard: BLOCKED "
                f"({len(self.matches)} match(es), "
                f"{self.files_scanned} files scanned, "
                f"{self.hashes_compared} hashes compared)"
            )
        return "\n".join(lines)


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


def _sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the set of blocked SHA-256 hex digests.

    Accepts either a JSON list of hex strings or a JSON object with a
    ``hashes`` list. Anything else is a configuration error.
    """
    if not os.path.isfile(path):
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError(
            f"blocked hash file {path} must be a JSON list or an object with 'hashes'"
        )

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError(
                f"blocked hash file {path} contains a non-string entry"
            )
        normalized = entry.strip().lower()
        if len(normalized) != 64 or any(c not in "0123456789abcdef" for c in normalized):
            raise GuardConfigError(
                f"blocked hash file {path} contains a non-SHA-256 entry"
            )
        hashes.add(normalized)
    return hashes


def _iter_files(roots: Iterable[str]) -> Iterator[str]:
    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        if not os.path.isdir(root):
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in _SKIP_DIRS]
            for name in filenames:
                ext = os.path.splitext(name)[1].lower()
                if ext in _SKIP_EXT:
                    continue
                yield os.path.join(dirpath, name)


def _iter_tokens(line: str) -> Iterator[str]:
    for match in _TOKEN_RE.finditer(line):
        yield match.group(0)


def scan(roots: Sequence[str], blocked: Set[str]) -> ScanReport:
    """Scan every file under ``roots`` for tokens whose SHA-256 is blocked."""
    files_scanned = 0
    hashes_compared = 0
    matches: List[Match] = []

    for path in _iter_files(roots):
        try:
            with open(path, "r", encoding="utf-8", errors="ignore") as handle:
                lines = handle.readlines()
        except OSError:
            continue
        files_scanned += 1
        for lineno, line in enumerate(lines, start=1):
            for token in _iter_tokens(line):
                digest = _sha256_hex(token)
                hashes_compared += 1
                if digest in blocked:
                    matches.append(
                        Match(
                            path=path,
                            line=lineno,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
                    )

    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def _parse_args(argv: Sequence[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hashes only, never plaintext names)."
    )
    parser.add_argument(
        "--hashes",
        default=os.path.join("docs", "factory-2.0", "blocked_hashes.json"),
        help="path to the blocked SHA-256 hash file",
    )
    parser.add_argument(
        "--root",
        action="append",
        dest="roots",
        default=None,
        help="root to scan (repeatable); defaults to the standard surfaces",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(sys.argv[1:] if argv is None else argv)
    roots = tuple(args.roots) if args.roots else DEFAULT_SURFACES
    try:
        blocked = load_blocked_hashes(args.hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = scan(roots, blocked)
    stream = sys.stdout if report.clean else sys.stderr
    print(report.render(), file=stream)
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
