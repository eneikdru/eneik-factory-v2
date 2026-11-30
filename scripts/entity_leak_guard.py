#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository artifacts for blocked entity names without ever holding the
names themselves in plaintext. The blocklist is a JSON document mapping a
salted SHA-256 digest to a stable opaque label (ENT-xxx). The scanner hashes
candidate tokens found in scanned files with the same salt and compares
digests only.

Exit codes:
    0 - scan completed, no blocked entity found
    1 - at least one blocked entity found (file and line reported)
    2 - usage / configuration error (missing target, bad blocklist, ...)

The guard fails loudly: a scan target that does not exist is a hard error,
never a silent pass.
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

DEFAULT_BLOCKLIST = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"

# Candidate token shape: word-ish runs of letters/digits/underscore/hyphen.
# We deliberately over-generate candidates and let the digest comparison
# decide; this keeps the guard blind to the actual blocked names.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

# Directories that are never scanned (build output, VCS internals, deps).
SKIP_DIRS = {
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
}

# File suffixes considered text artifacts worth scanning.
SCAN_SUFFIXES = {
    ".py",
    ".java",
    ".js",
    ".jsx",
    ".ts",
    ".tsx",
    ".svelte",
    ".json",
    ".yaml",
    ".yml",
    ".md",
    ".txt",
    ".properties",
    ".sql",
    ".html",
    ".css",
    ".xml",
    ".env",
    ".example",
}


class GuardConfigurationError(RuntimeError):
    """Raised when the guard cannot run safely (bad config, missing target)."""


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    label: str


@dataclass(frozen=True)
class ScanSummary:
    scanned_files: int
    scanned_tokens: int
    findings: Sequence[Finding]


def digest_token(token: str, salt: str) -> str:
    """Return the salted SHA-256 hex digest of a candidate token."""
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def load_blocklist(path: Path, salt: str) -> dict[str, str]:
    """Load the digest -> label blocklist.

    The blocklist file must contain only salted SHA-256 digests. Any entry
    whose key is not a 64-character hex string is rejected so that a plaintext
    name can never be smuggled into the blocklist.
    """
    if not path.exists():
        raise GuardConfigurationError(f"blocklist not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise GuardConfigurationError(f"blocklist is not valid JSON: {path}: {exc}") from exc

    entries = raw.get("blocked") if isinstance(raw, dict) else None
    if not isinstance(entries, dict):
        raise GuardConfigurationError(
            f"blocklist must be an object with a 'blocked' digest map: {path}"
        )

    hex64 = re.compile(r"^[0-9a-f]{64}$")
    blocklist: dict[str, str] = {}
    for key, label in entries.items():
        if not isinstance(key, str) or not hex64.match(key):
            raise GuardConfigurationError(
                "blocklist contains a non-digest key; only salted SHA-256 "
                "digests are permitted"
            )
        if not isinstance(label, str) or not label:
            raise GuardConfigurationError("blocklist label must be a non-empty string")
        blocklist[key] = label
    return blocklist


def iter_scan_files(target: Path) -> Iterator[Path]:
    """Yield text files under target, skipping build/VCS directories."""
    if target.is_file():
        yield target
        return
    for root, dirs, files in os.walk(target):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for name in files:
            candidate = Path(root) / name
            if candidate.suffix.lower() in SCAN_SUFFIXES or candidate.name.startswith(".env"):
                yield candidate


def scan(target: Path, blocklist: dict[str, str], salt: str) -> ScanSummary:
    """Scan target for blocked entities, returning a summary of findings."""
    if not target.exists():
        raise GuardConfigurationError(f"scan target does not exist: {target}")

    scanned_files = 0
    scanned_tokens = 0
    findings: list[Finding] = []

    for file_path in iter_scan_files(target):
        try:
            text = file_path.read_text(encoding="utf-8", errors="replace")
        except OSError as exc:
            raise GuardConfigurationError(f"cannot read {file_path}: {exc}") from exc
        scanned_files += 1
        for line_no, line in enumerate(text.splitlines(), start=1):
            for match in TOKEN_RE.finditer(line):
                scanned_tokens += 1
                label = blocklist.get(digest_token(match.group(0), salt))
                if label is not None:
                    findings.append(Finding(path=str(file_path), line=line_no, label=label))

    return ScanSummary(
        scanned_files=scanned_files,
        scanned_tokens=scanned_tokens,
        findings=findings,
    )


def resolve_salt(explicit: str | None) -> str:
    """Resolve the salt from CLI, environment, or a deterministic default.

    The salt is not a secret; it only prevents trivial rainbow-table reversal
    of the digest blocklist. It must be stable across runs so digests match.
    """
    if explicit:
        return explicit
    env_value = os.environ.get(DEFAULT_SALT_ENV)
    if env_value:
        return env_value
    return "eneik-entity-leak-guard-v1"


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (digest-only blocklist)."
    )
    parser.add_argument(
        "target",
        nargs="?",
        default=".",
        help="File or directory to scan (default: current directory).",
    )
    parser.add_argument(
        "--blocklist",
        default=str(DEFAULT_BLOCKLIST),
        help=f"Path to the digest blocklist (default: {DEFAULT_BLOCKLIST}).",
    )
    parser.add_argument(
        "--salt",
        default=None,
        help=f"Salt for digesting tokens (default: ${DEFAULT_SALT_ENV} or built-in).",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    salt = resolve_salt(args.salt)
    try:
        blocklist = load_blocklist(Path(args.blocklist), salt)
        summary = scan(Path(args.target), blocklist, salt)
    except GuardConfigurationError as exc:
        print(f"entity_leak_guard: ERROR: {exc}", file=sys.stderr)
        return 2

    if summary.findings:
        for finding in summary.findings:
            print(
                f"entity_leak_guard: BLOCKED {finding.label} at "
                f"{finding.path}:{finding.line}",
                file=sys.stderr,
            )
        print(
            f"entity_leak_guard: {len(summary.findings)} blocked entit"
            f"{'y' if len(summary.findings) == 1 else 'ies'} found in "
            f"{summary.scanned_files} scanned artifact(s)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: scanned {summary.scanned_files} artifact(s), "
        f"{summary.scanned_tokens} token(s); no blocked entities found"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
