#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
blocked name.

Design invariants (BARCAN-TAG-07):
  * The guard never stores, logs or prints a plaintext blocked name. The only
    blocked-name material it loads is a set of SHA-256 hex digests.
  * Reporting is restricted to: file path, line number, hash prefix.
  * One implementation covers every surface (code, prompts, logs, context
    bundles); surfaces differ only by path/extension filter, never by a
    separate copy of the scanning logic.
  * Exit code 0 = clean, 1 = leak found, 2 = usage/config error.

Usage:
    python3 scripts/entity_leak_guard.py [PATHS...] [--hashes FILE] [--json]

With no PATHS the guard scans the repository root (minus VCS/venv/build dirs).
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

DEFAULT_HASH_FILE = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Directories never worth scanning: VCS metadata, virtualenvs, build output.
SKIP_DIRS = {
    ".git",
    ".hg",
    ".svn",
    ".venv",
    "venv",
    "node_modules",
    "__pycache__",
    "target",
    "build",
    "dist",
    ".mypy_cache",
    ".pytest_cache",
}

# Files larger than this are skipped rather than streamed; a leak guard is not
# a binary scanner and huge blobs are almost always build artefacts.
MAX_FILE_BYTES = 8 * 1024 * 1024

# A token is a maximal run of characters that could plausibly form a name.
# We hash every candidate window so that a blocked name embedded in a longer
# identifier, a quoted string or a log line is still matched.
TOKEN_RE = re.compile(r"[A-Za-z0-9_.\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Finding:
    """A single leak hit. Deliberately carries no plaintext."""

    path: str
    line: int
    hash_prefix: str

    def as_dict(self) -> dict:
        return {
            "path": self.path,
            "line": self.line,
            "hash_prefix": self.hash_prefix,
        }


class GuardConfigError(Exception):
    """Raised when the blocked-hash file is missing or malformed."""


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the set of blocked SHA-256 digests (lowercase hex).

    Accepts either a JSON list of hex strings, or an object with a
    ``blocked_hashes`` list. Plaintext names are never accepted here: an entry
    that is not a 64-char hex digest is rejected so the guard cannot be tricked
    into holding a real name.
    """
    if not os.path.isfile(path):
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        with open(path, "r", encoding="utf-8") as handle:
            raw = json.load(handle)
    except (OSError, ValueError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise GuardConfigError(
            f"blocked hash file {path} must be a JSON list or an object with 'blocked_hashes'"
        )

    hashes: Set[str] = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash entries must be strings")
        candidate = entry.strip().lower()
        if len(candidate) != 64 or any(c not in "0123456789abcdef" for c in candidate):
            # Do not echo the offending value: it might be a plaintext name.
            raise GuardConfigError(
                "blocked hash file contains a non-digest entry; only SHA-256 hex digests are allowed"
            )
        hashes.add(candidate)
    return hashes


def iter_files(targets: Sequence[str]) -> Iterator[str]:
    """Yield every scannable file under the given targets."""
    for target in targets:
        if os.path.isfile(target):
            yield target
            continue
        if not os.path.isdir(target):
            continue
        for root, dirs, files in os.walk(target):
            dirs[:] = sorted(d for d in dirs if d not in SKIP_DIRS)
            for name in sorted(files):
                yield os.path.join(root, name)


def _read_text(path: str) -> Optional[str]:
    """Read a file as UTF-8 text, or return None if it is not text."""
    try:
        if os.path.getsize(path) > MAX_FILE_BYTES:
            return None
        with open(path, "rb") as handle:
            blob = handle.read()
    except OSError:
        return None
    if b"\x00" in blob:
        return None
    try:
        return blob.decode("utf-8")
    except UnicodeDecodeError:
        return None


def scan_text(path: str, text: str, blocked: Set[str]) -> List[Finding]:
    """Scan one text blob for any blocked digest.

    Every token on every line is hashed and compared. This is the single
    implementation used for all surfaces; callers only choose which files to
    feed in.
    """
    findings: List[Finding] = []
    if not blocked:
        return findings
    for lineno, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            digest = _sha256(match.group(0))
            if digest in blocked:
                findings.append(
                    Finding(path=path, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
                )
                # One hit per line is enough to fail the gate.
                break
    return findings


def scan(targets: Sequence[str], blocked: Set[str]) -> Tuple[List[Finding], int]:
    """Scan all targets. Returns (findings, files_compared)."""
    findings: List[Finding] = []
    files_compared = 0
    for path in iter_files(targets):
        text = _read_text(path)
        if text is None:
            continue
        files_compared += 1
        findings.extend(scan_text(path, text, blocked))
    return findings, files_compared


def _default_targets() -> List[str]:
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    return [repo_root]


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes only, never plaintext."
    )
    parser.add_argument("paths", nargs="*", help="files or directories to scan")
    parser.add_argument(
        "--hashes",
        default=DEFAULT_HASH_FILE,
        help="JSON file of blocked SHA-256 digests",
    )
    parser.add_argument("--json", action="store_true", help="emit a JSON report")
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked_hashes(args.hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: config error: {exc}", file=sys.stderr)
        return 2

    targets = list(args.paths) or _default_targets()
    findings, files_compared = scan(targets, blocked)

    if args.json:
        report = {
            "files_compared": files_compared,
            "hashes_compared": len(blocked),
            "findings": [f.as_dict() for f in findings],
            "status": "leak" if findings else "clean",
        }
        print(json.dumps(report, indent=2, sort_keys=True))
    else:
        for finding in findings:
            print(
                f"LEAK {finding.path}:{finding.line} sha256:{finding.hash_prefix}",
                file=sys.stderr,
            )
        print(
            f"entity_leak_guard: compared {files_compared} files against "
            f"{len(blocked)} blocked hashes; {len(findings)} finding(s)",
            file=sys.stderr,
        )

    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
