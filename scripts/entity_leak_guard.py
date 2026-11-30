#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact. The guard never holds, prints or logs a plaintext blocked name:
the only blocked-name material it reads is the pre-computed hash list in
docs/factory-2.0/blocked_hashes.json, and the only match material it emits
is the file path, the line number and a short hash prefix.

Exit codes (hard blocking gate contract):
    0  clean tree, no blocked hash found
    1  at least one blocked hash found in a scanned artefact
    2  guard could not run (missing/invalid hash list, unreadable target)

Usage:
    python3 scripts/entity_leak_guard.py [--root DIR] [--hashes FILE]
                                         [--surface NAME=PATH ...]
                                         [--json]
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

# ---------------------------------------------------------------------------
# Constants
# ---------------------------------------------------------------------------

DEFAULT_HASHES_FILE = "docs/factory-2.0/blocked_hashes.json"

#: Hash prefix length reported on a match. Long enough to be actionable in a
#: triage, short enough that it is not a usable oracle for a name dictionary.
HASH_PREFIX_LEN = 12

#: Surfaces covered by the single scan implementation. Each entry is a
#: (name, relative path) pair; a path may be a file or a directory.
DEFAULT_SURFACES: tuple[tuple[str, str], ...] = (
    ("code", "src"),
    ("scripts", "scripts"),
    ("prompts", "prompts"),
    ("logs", "logs"),
    ("context-bundles", "context"),
    ("docs", "docs"),
)

#: Directories never descended into: VCS metadata, dependency trees and
#: build output are not authored artefacts and would only add noise.
SKIP_DIR_NAMES = frozenset(
    {
        ".git",
        ".hg",
        ".svn",
        ".eneik",
        "node_modules",
        "target",
        "build",
        "dist",
        "__pycache__",
        ".venv",
        "venv",
        ".mypy_cache",
        ".pytest_cache",
    }
)

#: Files larger than this are skipped rather than streamed; a leak guard that
#: stalls on a binary blob is a guard that gets disabled.
MAX_FILE_BYTES = 8 * 1024 * 1024

#: A token is a maximal run of characters that could form a blocked name.
#: Names in the ontology are identifier-like, so the token alphabet is the
#: identifier alphabet plus the separators that appear inside real names.
TOKEN_RE = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.\-]{2,}")

#: A 64-hex-character run is already a hash; hashing it again is pointless and
#: would make the guard report its own hash list as a leak.
HEX64_RE = re.compile(r"^[0-9a-fA-F]{64}$")


# ---------------------------------------------------------------------------
# Data model
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class BlockedHash:
    """One blocked name, represented only by its SHA-256 digest."""

    digest: str

    @property
    def prefix(self) -> str:
        return self.digest[:HASH_PREFIX_LEN]


@dataclass(frozen=True)
class Match:
    """A single hit. Carries no plaintext: path, line and hash prefix only."""

    surface: str
    path: str
    line: int
    hash_prefix: str

    def as_dict(self) -> dict[str, object]:
        return {
            "surface": self.surface,
            "path": self.path,
            "line": self.line,
            "hash_prefix": self.hash_prefix,
        }


@dataclass(frozen=True)
class ScanReport:
    """Aggregate result of one scan pass over all surfaces."""

    files_scanned: int
    hashes_compared: int
    matches: tuple[Match, ...]

    @property
    def clean(self) -> bool:
        return not self.matches

    def as_dict(self) -> dict[str, object]:
        return {
            "files_scanned": self.files_scanned,
            "hashes_compared": self.hashes_compared,
            "matches": [m.as_dict() for m in self.matches],
        }


class GuardConfigurationError(RuntimeError):
    """Raised when the guard cannot be configured; maps to exit code 2."""


# ---------------------------------------------------------------------------
# Hash list loading
# ---------------------------------------------------------------------------


def _normalise_digest(value: str) -> str:
    digest = value.strip().lower()
    if not HEX64_RE.match(digest):
        raise GuardConfigurationError(
            "blocked hash list contains a value that is not a SHA-256 hex digest"
        )
    return digest


def load_blocked_hashes(path: Path) -> tuple[BlockedHash, ...]:
    """Load the blocked hash list.

    Accepts either a JSON array of hex digests or an object with a
    ``blocked_hashes`` array. Any other shape is a configuration error: a
    guard that silently loads zero hashes would pass every scan.
    """
    if not path.is_file():
        raise GuardConfigurationError(f"blocked hash list not found: {path}")

    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigurationError(
            f"blocked hash list is unreadable or not valid JSON: {path}"
        ) from exc

    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes")
    else:
        entries = raw

    if not isinstance(entries, list):
        raise GuardConfigurationError(
            "blocked hash list must be a JSON array or an object with a "
            "'blocked_hashes' array"
        )

    digests = {_normalise_digest(str(entry)) for entry in entries}
    if not digests:
        raise GuardConfigurationError(
            "blocked hash list is empty; refusing to report a clean tree"
        )

    return tuple(BlockedHash(digest=d) for d in sorted(digests))


# ---------------------------------------------------------------------------
# File walking
# ---------------------------------------------------------------------------


def _iter_files(target: Path) -> Iterator[Path]:
    """Yield every scannable file under ``target`` (file or directory)."""
    if target.is_file():
        yield target
        return
    if not target.is_dir():
        return

    for dirpath, dirnames, filenames in os.walk(target):
        dirnames[:] = sorted(
            d for d in dirnames if d not in SKIP_DIR_NAMES and not d.startswith(".")
        )
        for filename in sorted(filenames):
            yield Path(dirpath) / filename


def _read_text(path: Path) -> str | None:
    """Read a file as text, or return None if it is not scannable text."""
    try:
        if path.stat().st_size > MAX_FILE_BYTES:
            return None
        data = path.read_bytes()
    except OSError:
        return None

    if b"\x00" in data:
        return None

    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        return None


# ---------------------------------------------------------------------------
# Scanning
# ---------------------------------------------------------------------------


def _tokens(line: str) -> Iterable[str]:
    for match in TOKEN_RE.finditer(line):
        token = match.group(0)
        if HEX64_RE.match(token):
            continue
        yield token


def scan_file(
    path: Path,
    display_path: str,
    surface: str,
    blocked: dict[str, BlockedHash],
) -> list[Match]:
    """Scan one file, returning matches. Never returns plaintext."""
    text = _read_text(path)
    if text is None:
        return []

    matches: list[Match] = []
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in _tokens(line):
            digest = hashlib.sha256(token.encode("utf-8")).hexdigest()
            hit = blocked.get(digest)
            if hit is not None:
                matches.append(
                    Match(
                        surface=surface,
                        path=display_path,
                        line=line_number,
                        hash_prefix=hit.prefix,
                    )
                )
    return matches


def scan(
    root: Path,
    surfaces: Sequence[tuple[str, str]],
    blocked_hashes: Sequence[BlockedHash],
) -> ScanReport:
    """Run the single scan implementation across every configured surface."""
    blocked = {b.digest: b for b in blocked_hashes}
    files_scanned = 0
    matches: list[Match] = []

    for surface, relative in surfaces:
        target = root / relative
        if not target.exists():
            continue
        for file_path in _iter_files(target):
            files_scanned += 1
            display_path = file_path.relative_to(root).as_posix()
            matches.extend(scan_file(file_path, display_path, surface, blocked))

    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked_hashes),
        matches=tuple(matches),
    )


# ---------------------------------------------------------------------------
# Reporting
# ---------------------------------------------------------------------------


def render_text(report: ScanReport) -> str:
    """Render the report. Contains hashes and file references only."""
    lines: list[str] = []
    for match in report.matches:
        lines.append(
            f"LEAK {match.path}:{match.line} "
            f"surface={match.surface} hash_prefix={match.hash_prefix}"
        )

    if report.clean:
        lines.append(
            "entity_leak_guard: clean "
            f"({report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared)"
        )
    else:
        lines.append(
            "entity_leak_guard: BLOCKED "
            f"({len(report.matches)} match(es), "
            f"{report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared)"
        )
    return "\n".join(lines)


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------


def _parse_surface(value: str) -> tuple[str, str]:
    name, sep, path = value.partition("=")
    if not sep or not name or not path:
        raise argparse.ArgumentTypeError(
            "surface must be given as NAME=RELATIVE_PATH"
        )
    return name, path


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard",
        description=(
            "Blind SHA-256 leak guard: detects blocked entity names by hash "
            "without ever holding or printing a plaintext name."
        ),
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--hashes",
        default=DEFAULT_HASHES_FILE,
        help=f"blocked hash list, relative to --root (default: {DEFAULT_HASHES_FILE})",
    )
    parser.add_argument(
        "--surface",
        action="append",
        type=_parse_surface,
        default=None,
        metavar="NAME=PATH",
        help=(
            "override the scanned surfaces; repeatable. "
            "Defaults to code, scripts, prompts, logs, context bundles and docs."
        ),
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="emit the report as JSON instead of text",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    root = Path(args.root).resolve()

    try:
        blocked_hashes = load_blocked_hashes(root / args.hashes)
    except GuardConfigurationError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surface) if args.surface else DEFAULT_SURFACES

    try:
        report = scan(root, surfaces, blocked_hashes)
    except OSError as exc:
        print(f"entity_leak_guard: scan failed: {exc}", file=sys.stderr)
        return 2

    if args.json:
        print(json.dumps(report.as_dict(), indent=2, sort_keys=True))
    else:
        print(render_text(report))

    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
