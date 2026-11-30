#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard never receives, stores or emits plaintext blocked names. It only
loads precomputed digests from a blocked-hash manifest and compares digests of
candidate tokens found in the scanned surfaces.

Exit codes:
    0  clean tree, no blocked hash matched
    1  at least one blocked hash matched
    2  configuration / usage error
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

# Surfaces covered by the single implementation: code, prompts, logs and
# context bundles. Each entry is a directory (relative to the scan root) plus
# the file extensions considered part of that surface.
DEFAULT_SURFACES: Tuple[Tuple[str, Tuple[str, ...]], ...] = (
    ("src", (".java", ".kt", ".py", ".js", ".ts", ".svelte", ".json", ".yaml", ".yml", ".properties", ".sql")),
    ("scripts", (".py", ".sh", ".js", ".ts")),
    ("docs", (".md", ".json", ".yaml", ".yml", ".txt")),
    ("prompts", (".md", ".txt", ".json", ".yaml", ".yml")),
    ("logs", (".log", ".txt", ".json")),
    ("context", (".md", ".txt", ".json", ".yaml", ".yml")),
    ("contexts", (".md", ".txt", ".json", ".yaml", ".yml")),
    ("bundles", (".md", ".txt", ".json", ".yaml", ".yml")),
)

# Directories that are never scanned: VCS metadata, build output, dependencies.
SKIP_DIRS: Set[str] = {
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

# A candidate token is a maximal run of identifier-ish characters. This is
# deliberately broad so that names embedded in prose, code or JSON are found.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-hash match. Contains no plaintext name."""

    path: str
    line: int
    hash_prefix: str


class GuardConfigError(Exception):
    """Raised when the blocked-hash manifest is missing or malformed."""


def sha256_hex(token: str) -> str:
    """Return the lowercase hex SHA-256 digest of a token."""

    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(manifest_path: str) -> Set[str]:
    """Load the set of blocked SHA-256 digests from a JSON manifest.

    The manifest is expected to be a JSON object with a ``hashes`` array of
    hex digests, or a bare JSON array of hex digests. Only digests are read;
    the guard never needs or accepts plaintext names.
    """

    if not os.path.isfile(manifest_path):
        raise GuardConfigError(
            "blocked-hash manifest not found: %s" % manifest_path
        )

    try:
        with open(manifest_path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except (OSError, ValueError) as exc:
        raise GuardConfigError(
            "cannot read blocked-hash manifest %s: %s" % (manifest_path, exc)
        ) from exc

    if isinstance(payload, dict):
        raw_hashes = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw_hashes = payload
    else:
        raise GuardConfigError(
            "blocked-hash manifest must be an object or array: %s" % manifest_path
        )

    if not isinstance(raw_hashes, list):
        raise GuardConfigError(
            "blocked-hash manifest 'hashes' must be an array: %s" % manifest_path
        )

    blocked: Set[str] = set()
    for entry in raw_hashes:
        if not isinstance(entry, str):
            raise GuardConfigError(
                "blocked-hash manifest contains a non-string entry: %s" % manifest_path
            )
        digest = entry.strip().lower()
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise GuardConfigError(
                "blocked-hash manifest contains a non-SHA-256 entry: %s" % manifest_path
            )
        blocked.add(digest)

    return blocked


def iter_surface_files(root: str, surfaces: Sequence[Tuple[str, Tuple[str, ...]]]) -> Iterator[str]:
    """Yield file paths for every configured surface under ``root``."""

    for relative_dir, extensions in surfaces:
        surface_root = os.path.join(root, relative_dir)
        if not os.path.isdir(surface_root):
            continue
        for dirpath, dirnames, filenames in os.walk(surface_root):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for filename in sorted(filenames):
                if not filename.endswith(extensions):
                    continue
                yield os.path.join(dirpath, filename)


def scan_file(path: str, blocked: Set[str]) -> Iterator[Match]:
    """Yield matches for a single file. Never emits plaintext tokens."""

    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for line_number, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = sha256_hex(token)
                    if digest in blocked:
                        yield Match(
                            path=path,
                            line=line_number,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
    except OSError:
        # Unreadable files are skipped rather than aborting the whole scan.
        return


def scan(root: str, blocked: Set[str], surfaces: Sequence[Tuple[str, Tuple[str, ...]]]) -> Tuple[List[Match], int]:
    """Scan all surfaces. Returns (matches, files_compared)."""

    matches: List[Match] = []
    files_compared = 0
    for path in iter_surface_files(root, surfaces):
        files_compared += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_compared


def format_report(matches: Iterable[Match], files_compared: int, hashes_compared: int) -> str:
    """Render a report containing only paths, line numbers and hash prefixes."""

    lines: List[str] = []
    match_list = list(matches)
    if match_list:
        lines.append("BLOCKED HASH MATCHES: %d" % len(match_list))
        for match in match_list:
            lines.append(
                "%s:%d hash_prefix=%s" % (match.path, match.line, match.hash_prefix)
            )
    else:
        lines.append("No blocked hash matches.")
    lines.append(
        "Compared %d files against %d blocked hashes."
        % (files_compared, hashes_compared)
    )
    return "\n".join(lines)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: compares blocked-name hashes against scanned artefacts."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="Scan root directory (default: current directory).",
    )
    parser.add_argument(
        "--manifest",
        default=os.path.join("docs", "factory-2.0", "blocked_hashes.json"),
        help="Path to the blocked-hash manifest (default: docs/factory-2.0/blocked_hashes.json).",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked_hashes(args.manifest)
    except GuardConfigError as exc:
        print("entity_leak_guard: %s" % exc, file=sys.stderr)
        return 2

    matches, files_compared = scan(args.root, blocked, DEFAULT_SURFACES)
    report = format_report(matches, files_compared, len(blocked))
    print(report)

    return 1 if matches else 0


if __name__ == "__main__":
    sys.exit(main())
