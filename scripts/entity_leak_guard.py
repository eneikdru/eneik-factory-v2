#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real name.

The guard is deliberately blind: it loads only digests from the blocked-hash
registry, hashes candidate tokens found in the scanned surfaces, and reports a
file path, a line number and a short digest prefix. It never stores, echoes or
logs a plaintext blocked name.

Exit codes:
    0 - clean tree, no blocked digest matched
    1 - at least one blocked digest matched
    2 - configuration or usage error (missing registry, unreadable path)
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

# Surfaces covered by the single scan implementation. Every surface is walked by
# the same code path; there is no per-surface copy of the matching logic.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "src/main/resources",
)

# Files that must never be treated as leaks: the guard's own source and the
# digest registry itself legitimately contain digest material.
SELF_EXCLUSIONS: Tuple[str, ...] = (
    os.path.join("scripts", "entity_leak_guard.py"),
    os.path.join("docs", "factory-2.0", "blocked_hashes.json"),
)

# Candidate token shape: identifier-like runs. Names are matched as whole
# tokens so that a substring of an unrelated word is not a false positive.
TOKEN_PATTERN = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

# Digest prefixes shorter than this are not reported; they would be too weak to
# be useful and could hint at the underlying name.
MIN_REPORT_PREFIX = 12

BINARY_SUFFIXES = frozenset(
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
    }
)


@dataclass(frozen=True)
class Match:
    """A single blocked-digest hit. Contains no plaintext name by design."""

    path: str
    line: int
    digest_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.digest_prefix}"


class GuardConfigError(Exception):
    """Raised when the guard cannot be configured safely."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_digests(registry_path: str) -> frozenset[str]:
    """Load the set of blocked SHA-256 digests from the registry file.

    The registry stores digests only. If a plaintext name is ever found in the
    registry, the guard refuses to run rather than risk echoing it.
    """
    if not os.path.isfile(registry_path):
        raise GuardConfigError(f"blocked-hash registry not found: {registry_path}")

    with open(registry_path, "r", encoding="utf-8") as handle:
        try:
            payload = json.load(handle)
        except json.JSONDecodeError as exc:
            raise GuardConfigError(
                f"blocked-hash registry is not valid JSON: {registry_path}"
            ) from exc

    raw_entries: Iterable[object]
    if isinstance(payload, dict):
        raw_entries = payload.get("hashes", payload.get("blocked_hashes", []))
    elif isinstance(payload, list):
        raw_entries = payload
    else:
        raise GuardConfigError(
            f"blocked-hash registry has unsupported shape: {registry_path}"
        )

    digests: set[str] = set()
    for entry in raw_entries:
        if isinstance(entry, str):
            candidate = entry.strip().lower()
        elif isinstance(entry, dict):
            candidate = str(entry.get("sha256", "")).strip().lower()
        else:
            continue
        if not candidate:
            continue
        if not re.fullmatch(r"[0-9a-f]{64}", candidate):
            # A non-digest entry would mean the registry holds plaintext. Refuse
            # to proceed so the guard never becomes a plaintext carrier.
            raise GuardConfigError(
                "blocked-hash registry contains a non-digest entry; "
                "refusing to run with plaintext material present"
            )
        digests.add(candidate)

    return frozenset(digests)


def iter_files(surfaces: Sequence[str], root: str) -> Iterator[str]:
    """Yield every scannable file under the given surfaces."""
    for surface in surfaces:
        absolute = surface if os.path.isabs(surface) else os.path.join(root, surface)
        if os.path.isfile(absolute):
            yield absolute
            continue
        if not os.path.isdir(absolute):
            continue
        for dirpath, dirnames, filenames in os.walk(absolute):
            dirnames[:] = sorted(
                name
                for name in dirnames
                if name not in {".git", "node_modules", "target", "build", "dist"}
            )
            for filename in sorted(filenames):
                yield os.path.join(dirpath, filename)


def is_excluded(path: str, root: str) -> bool:
    relative = os.path.relpath(path, root)
    return relative in SELF_EXCLUSIONS


def is_binary(path: str) -> bool:
    return os.path.splitext(path)[1].lower() in BINARY_SUFFIXES


def scan_file(path: str, blocked: frozenset[str]) -> List[Match]:
    """Scan one file for blocked digests. Returns matches, never plaintext."""
    matches: List[Match] = []
    if is_binary(path):
        return matches

    try:
        with open(path, "r", encoding="utf-8", errors="ignore") as handle:
            for line_number, line in enumerate(handle, start=1):
                for token in TOKEN_PATTERN.findall(line):
                    digest = sha256_hex(token)
                    if digest in blocked:
                        matches.append(
                            Match(
                                path=path,
                                line=line_number,
                                digest_prefix=digest[:MIN_REPORT_PREFIX],
                            )
                        )
    except OSError:
        # An unreadable file is not a leak; skip it rather than abort the scan.
        return matches

    return matches


def scan(surfaces: Sequence[str], blocked: frozenset[str], root: str) -> Tuple[List[Match], int]:
    """Run the single scan implementation over all surfaces.

    Returns the matches found and the number of files actually compared.
    """
    matches: List[Match] = []
    files_compared = 0
    for path in iter_files(surfaces, root):
        if is_excluded(path, root):
            continue
        files_compared += 1
        matches.extend(scan_file(path, blocked))
    return matches, files_compared


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports digests, never names."
    )
    parser.add_argument(
        "--registry",
        default=os.path.join("docs", "factory-2.0", "blocked_hashes.json"),
        help="path to the blocked SHA-256 digest registry",
    )
    parser.add_argument(
        "--root",
        default=".",
        help="repository root used to resolve relative surfaces",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="surface to scan; may be repeated (defaults to the built-in list)",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    root = os.path.abspath(args.root)
    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES

    try:
        blocked = load_blocked_digests(
            args.registry if os.path.isabs(args.registry) else os.path.join(root, args.registry)
        )
    except GuardConfigError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return 2

    matches, files_compared = scan(surfaces, blocked, root)

    if matches:
        for match in matches:
            print(match.render())
        print(
            f"entity_leak_guard: {len(matches)} blocked digest match(es) across "
            f"{files_compared} file(s) compared against {len(blocked)} hash(es)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: clean - {files_compared} file(s) compared against "
        f"{len(blocked)} hash(es)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
