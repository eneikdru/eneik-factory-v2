#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
blocked name. The guard never reads the plaintext of a blocked name: it only
loads pre-computed hashes from the blocked-hash registry and hashes candidate
tokens found in scanned files.

Surfaces covered by this single implementation:
  - source code
  - prompts
  - logs
  - context bundles

Exit codes:
  0  clean tree, no blocked hash matched
  1  at least one blocked hash matched (leak detected)
  2  usage / configuration error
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

DEFAULT_HASH_REGISTRY = Path("docs/factory-2.0/blocked_hashes.json")

# Directories that are never product artefacts and must not be scanned.
EXCLUDED_DIR_NAMES = {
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

# Files that legitimately contain hashes of blocked names and must not be
# treated as leaks themselves.
SELF_EXCLUDED_FILES = {
    "scripts/entity_leak_guard.py",
    "docs/factory-2.0/blocked_hashes.json",
    "docs/security/entity-leak-guard.md",
}

# A candidate token is a run of word characters, dots, dashes or slashes long
# enough to be a meaningful name. Short tokens are skipped to keep the scan
# cheap and to avoid hashing every single character.
TOKEN_RE = re.compile(r"[A-Za-z0-9_./-]{4,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    path: str
    line: int
    hash_prefix: str


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Sequence[Match]

    @property
    def clean(self) -> bool:
        return not self.matches


def sha256_hex(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(registry_path: Path) -> set[str]:
    """Load the set of blocked SHA-256 hashes.

    The registry is a JSON document of the form::

        {"hashes": ["<64 hex chars>", ...]}

    Only hashes are accepted; any plaintext entry is rejected so the guard
    never holds a real blocked name in memory.
    """
    if not registry_path.is_file():
        raise SystemExit(
            f"entity_leak_guard: blocked hash registry not found: {registry_path}"
        )
    try:
        raw = json.loads(registry_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise SystemExit(
            f"entity_leak_guard: cannot read blocked hash registry: {exc}"
        )

    if isinstance(raw, dict):
        entries = raw.get("hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise SystemExit(
            "entity_leak_guard: blocked hash registry must be a list or an "
            "object with a 'hashes' key"
        )

    hashes: set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise SystemExit(
                "entity_leak_guard: blocked hash registry entries must be strings"
            )
        normalised = entry.strip().lower()
        if len(normalised) != 64 or not re.fullmatch(r"[0-9a-f]{64}", normalised):
            # Never echo the offending entry: it may be plaintext.
            raise SystemExit(
                "entity_leak_guard: blocked hash registry contains a non-hash "
                "entry; refusing to load plaintext blocked names"
            )
        hashes.add(normalised)
    return hashes


def iter_scan_targets(root: Path, explicit: Sequence[Path]) -> Iterator[Path]:
    """Yield every file to scan under a single traversal."""
    if explicit:
        for candidate in explicit:
            path = candidate if candidate.is_absolute() else root / candidate
            if path.is_dir():
                yield from _walk(path, root)
            elif path.is_file():
                yield path
        return
    yield from _walk(root, root)


def _walk(directory: Path, root: Path) -> Iterator[Path]:
    for dirpath, dirnames, filenames in os.walk(directory):
        dirnames[:] = sorted(
            name for name in dirnames if name not in EXCLUDED_DIR_NAMES
        )
        for filename in sorted(filenames):
            path = Path(dirpath) / filename
            try:
                rel = path.relative_to(root).as_posix()
            except ValueError:
                rel = path.as_posix()
            if rel in SELF_EXCLUDED_FILES:
                continue
            yield path


def scan_file(path: Path, blocked: set[str]) -> Iterator[Match]:
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return
    for line_no, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                yield Match(
                    path=str(path),
                    line=line_no,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(
    root: Path,
    blocked: set[str],
    explicit: Sequence[Path] = (),
) -> ScanReport:
    files_scanned = 0
    matches: list[Match] = []
    for path in iter_scan_targets(root, explicit):
        files_scanned += 1
        matches.extend(scan_file(path, blocked))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked),
        matches=matches,
    )


def render_report(report: ScanReport) -> str:
    lines = [
        f"entity_leak_guard: files scanned: {report.files_scanned}",
        f"entity_leak_guard: hashes compared: {report.hashes_compared}",
    ]
    if report.clean:
        lines.append("entity_leak_guard: result: clean")
    else:
        lines.append(f"entity_leak_guard: result: {len(report.matches)} leak(s)")
        for match in report.matches:
            lines.append(
                f"  {match.path}:{match.line} sha256:{match.hash_prefix}"
            )
    return "\n".join(lines)


def parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hashes only, never plaintext)."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--registry",
        default=str(DEFAULT_HASH_REGISTRY),
        help="path to the blocked hash registry",
    )
    parser.add_argument(
        "paths",
        nargs="*",
        help="optional explicit files or directories to scan",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    root = Path(args.root).resolve()
    registry = Path(args.registry)
    if not registry.is_absolute():
        registry = root / registry

    blocked = load_blocked_hashes(registry)
    explicit = [Path(p) for p in args.paths]
    report = scan(root, blocked, explicit)
    print(render_report(report))
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
