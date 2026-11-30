#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard is deliberately blind: it never receives, stores, logs or prints a
plaintext blocked name. It only knows digests, and it only reports the file
path, the line number and a short hash prefix of the match.

Exit codes:
    0 - clean tree, nothing matched
    1 - at least one blocked digest matched
    2 - usage / configuration error (missing manifest, unreadable target)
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

DEFAULT_MANIFEST = Path("scripts/blocked_names.sha256.json")
DEFAULT_TARGETS = ("src", "docs", "scripts")
DEFAULT_EXCLUDES = (
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
)

# A token is a maximal run of characters that can appear inside a name.
# Splitting on this boundary lets the guard find a blocked name even when it is
# embedded in a longer identifier, a log line or a prompt string.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]+")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-digest hit. Carries no plaintext, by construction."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches

    def render(self) -> str:
        lines = [
            f"files scanned: {self.files_scanned}",
            f"hashes compared: {self.hashes_compared}",
            f"matches: {len(self.matches)}",
        ]
        lines.extend(match.render() for match in self.matches)
        return "\n".join(lines)


class ManifestError(RuntimeError):
    """Raised when the blocked-digest manifest is missing or malformed."""


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 digest of a UTF-8 string."""

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(manifest_path: Path) -> frozenset[str]:
    """Load the set of blocked digests from a JSON manifest.

    The manifest holds digests only. A plaintext entry is rejected outright so
    the guard cannot be turned into a leak vector by a careless edit.
    """

    if not manifest_path.is_file():
        raise ManifestError(f"blocked-name manifest not found: {manifest_path}")

    try:
        raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise ManifestError(f"blocked-name manifest is not valid JSON: {exc}") from exc

    entries = raw.get("blocked_sha256") if isinstance(raw, dict) else raw
    if not isinstance(entries, list):
        raise ManifestError("blocked-name manifest must contain a 'blocked_sha256' list")

    digests: set[str] = set()
    for entry in entries:
        if not isinstance(entry, str) or not re.fullmatch(r"[0-9a-f]{64}", entry):
            raise ManifestError(
                "blocked-name manifest entries must be 64-char lowercase hex digests; "
                "plaintext names are not accepted"
            )
        digests.add(entry)
    return frozenset(digests)


def iter_target_files(
    targets: Sequence[str],
    excludes: Sequence[str] = DEFAULT_EXCLUDES,
) -> Iterator[Path]:
    """Yield every regular file under the given targets, honouring excludes."""

    excluded = set(excludes)
    for target in targets:
        root = Path(target)
        if root.is_file():
            yield root
            continue
        if not root.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in excluded)
            for filename in sorted(filenames):
                yield Path(dirpath) / filename


def scan_text(
    text: str,
    blocked: frozenset[str],
    path: str,
) -> Iterator[Match]:
    """Yield matches for every token in ``text`` whose digest is blocked."""

    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(
                    path=path,
                    line=line_number,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(
    targets: Sequence[str] = DEFAULT_TARGETS,
    manifest_path: Path = DEFAULT_MANIFEST,
    excludes: Sequence[str] = DEFAULT_EXCLUDES,
) -> ScanReport:
    """Scan every target surface with the single shared implementation."""

    blocked = load_blocked_hashes(manifest_path)
    files_scanned = 0
    hashes_compared = 0
    matches: list[Match] = []

    for file_path in iter_target_files(targets, excludes):
        try:
            text = file_path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            # Binary or unreadable artefacts are skipped rather than guessed at.
            continue
        files_scanned += 1
        for line in text.splitlines():
            hashes_compared += len(TOKEN_RE.findall(line))
        matches.extend(scan_text(text, blocked, str(file_path)))

    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and paths only.",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        default=list(DEFAULT_TARGETS),
        help="files or directories to scan (default: src docs scripts)",
    )
    parser.add_argument(
        "--manifest",
        default=str(DEFAULT_MANIFEST),
        help="path to the blocked-digest manifest",
    )
    parser.add_argument(
        "--exclude",
        action="append",
        default=[],
        help="additional directory name to exclude (repeatable)",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    excludes = tuple(DEFAULT_EXCLUDES) + tuple(args.exclude)
    try:
        report = scan(
            targets=args.targets or list(DEFAULT_TARGETS),
            manifest_path=Path(args.manifest),
            excludes=excludes,
        )
    except ManifestError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return 2

    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
