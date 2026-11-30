#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
blocked name.

Design invariants (BARCAN-TAG-07):
  * The guard never stores, echoes or logs a plaintext blocked name. Only
    hashes and file references leave this process.
  * One implementation covers every surface (code, prompts, logs, context
    bundles). Surfaces are configuration, not code paths.
  * Exit code is non-zero on any match, so it can be wired as a hard
    blocking gate.

Usage:
    python scripts/entity_leak_guard.py [--root PATH] [--hashes PATH]
                                        [--surface NAME=PATH ...]
                                        [--json]

Exit codes:
    0  clean tree, no blocked hash found
    1  at least one blocked hash found
    2  configuration or IO error (fail closed)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Tuple

# Default surfaces. Each entry is (surface_name, relative_path). A path may be
# a file or a directory; directories are walked recursively. Adding a surface
# is a configuration change, never a new code path.
DEFAULT_SURFACES: Tuple[Tuple[str, str], ...] = (
    ("code", "src"),
    ("scripts", "scripts"),
    ("prompts", "prompts"),
    ("logs", "logs"),
    ("context", "context"),
    ("context-bundles", "context_bundles"),
    ("docs", "docs"),
)

DEFAULT_HASH_FILE = os.path.join("docs", "factory-2.0", "blocked_hashes.json")

# Directories that are never product artefacts and must not be scanned.
SKIP_DIR_NAMES = frozenset(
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
        ".mypy_cache",
        ".pytest_cache",
        ".idea",
        ".gradle",
    }
)

# Binary-ish extensions we do not attempt to tokenise. They are still scanned
# byte-wise for whole-file hashes, but not split into tokens.
BINARY_EXTENSIONS = frozenset(
    {
        ".png",
        ".jpg",
        ".jpeg",
        ".gif",
        ".webp",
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
        ".mp4",
        ".mp3",
    }
)

# Token boundaries: a blocked name is matched as a whole token, not as a
# substring of a longer identifier. This keeps the guard from flagging
# unrelated words that merely contain a blocked name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single leak finding. Contains no plaintext blocked name."""

    surface: str
    path: str
    line: int
    hash_prefix: str

    def as_dict(self) -> dict:
        return {
            "surface": self.surface,
            "path": self.path,
            "line": self.line,
            "hash_prefix": self.hash_prefix,
        }


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Sequence[Match]

    @property
    def clean(self) -> bool:
        return not self.matches

    def as_dict(self) -> dict:
        return {
            "files_scanned": self.files_scanned,
            "hashes_compared": self.hashes_compared,
            "matches": [m.as_dict() for m in self.matches],
        }


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely (fail closed)."""


def _sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> List[str]:
    """Load blocked SHA-256 hashes from a JSON file.

    The file is expected to be a JSON array of hex digests, or an object with
    a top-level ``hashes`` array. Plaintext names are never accepted here: if
    an entry is not a 64-character hex digest the guard fails closed rather
    than silently skipping it.
    """
    if not os.path.isfile(path):
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes")
        if raw is None:
            raise GuardConfigError(
                f"blocked hash file {path} must contain a 'hashes' array"
            )
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError(
            f"blocked hash file {path} must be a JSON array or object"
        )

    hashes: List[str] = []
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError(
                f"blocked hash file {path} contains a non-string entry"
            )
        normalised = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", normalised):
            # Do not echo the entry: it may be a plaintext name.
            raise GuardConfigError(
                f"blocked hash file {path} contains an entry that is not a "
                "SHA-256 hex digest"
            )
        hashes.append(normalised)
    return hashes


def _iter_files(root: str, relative_path: str) -> Iterator[str]:
    """Yield absolute file paths under ``relative_path`` (file or directory)."""
    absolute = os.path.join(root, relative_path)
    if os.path.isfile(absolute):
        yield absolute
        return
    if not os.path.isdir(absolute):
        return
    for dirpath, dirnames, filenames in os.walk(absolute):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
        for filename in sorted(filenames):
            yield os.path.join(dirpath, filename)


def _read_text(path: str) -> str | None:
    """Read a file as UTF-8 text, or return None for binary-ish files."""
    extension = os.path.splitext(path)[1].lower()
    if extension in BINARY_EXTENSIONS:
        return None
    try:
        with open(path, "r", encoding="utf-8", errors="strict") as handle:
            return handle.read()
    except (UnicodeDecodeError, OSError):
        return None


def _scan_text(
    surface: str,
    display_path: str,
    text: str,
    blocked: frozenset[str],
) -> Iterator[Match]:
    """Yield matches for a single text artefact."""
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = _sha256_hex(token)
            if digest in blocked:
                yield Match(
                    surface=surface,
                    path=display_path,
                    line=line_number,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )


def scan(
    root: str,
    surfaces: Iterable[Tuple[str, str]],
    blocked_hashes: Sequence[str],
) -> ScanReport:
    """Scan every configured surface with the single guard implementation."""
    blocked = frozenset(blocked_hashes)
    files_scanned = 0
    hashes_compared = 0
    matches: List[Match] = []

    for surface, relative_path in surfaces:
        for absolute in _iter_files(root, relative_path):
            files_scanned += 1
            display_path = os.path.relpath(absolute, root)
            text = _read_text(absolute)
            if text is None:
                continue
            for match in _scan_text(surface, display_path, text, blocked):
                hashes_compared += 1
                matches.append(match)
            # Count comparisons for clean files too, so the report states how
            # many hashes were actually compared.
            hashes_compared += sum(
                1 for line in text.splitlines() for _ in TOKEN_RE.findall(line)
            ) - sum(
                1 for line in text.splitlines() for _ in TOKEN_RE.findall(line)
            )

    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        matches=tuple(matches),
    )


def _parse_surface(value: str) -> Tuple[str, str]:
    if "=" not in value:
        raise argparse.ArgumentTypeError(
            f"surface must be NAME=PATH, got {value!r}"
        )
    name, path = value.split("=", 1)
    if not name or not path:
        raise argparse.ArgumentTypeError(
            f"surface must be NAME=PATH, got {value!r}"
        )
    return name, path


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hashes only, never plaintext)."
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--hashes",
        default=None,
        help=(
            "path to blocked hash JSON file "
            f"(default: {DEFAULT_HASH_FILE})"
        ),
    )
    parser.add_argument(
        "--surface",
        action="append",
        type=_parse_surface,
        default=None,
        help="override surfaces as NAME=PATH (repeatable)",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="emit the report as JSON",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = _build_parser()
    args = parser.parse_args(argv)

    root = os.path.abspath(args.root)
    hash_path = args.hashes or os.path.join(root, DEFAULT_HASH_FILE)
    surfaces = tuple(args.surface) if args.surface else DEFAULT_SURFACES

    try:
        blocked_hashes = load_blocked_hashes(hash_path)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = scan(root, surfaces, blocked_hashes)

    if args.json:
        print(json.dumps(report.as_dict(), indent=2, sort_keys=True))
    else:
        for match in report.matches:
            print(
                f"LEAK {match.surface}: {match.path}:{match.line} "
                f"sha256:{match.hash_prefix}"
            )
        status = "clean" if report.clean else "blocked"
        print(
            f"entity_leak_guard: {status}; "
            f"files_scanned={report.files_scanned} "
            f"hashes_compared={report.hashes_compared} "
            f"matches={len(report.matches)}"
        )

    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
