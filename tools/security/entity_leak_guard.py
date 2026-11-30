#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository artifacts for blocked entity names without ever storing those
names in plaintext. The blocklist contains only salted SHA-256 digests; the
scanner hashes candidate tokens extracted from scanned files and compares the
resulting digests against the blocklist.

Exit codes:
    0 - scan completed, no blocked tokens found
    1 - at least one blocked token found (file and line reported)
    2 - scan target missing / unusable (fail loudly, never silently pass)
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
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_SALT_FALLBACK = "eneik-entity-leak-guard-v1"

# Candidate token shape: entity-like identifiers (letters, digits, underscore,
# hyphen). Deliberately broad so obfuscated variants still get hashed.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,64}")

# Directories never worth scanning; kept local to this tool, not the root ignore.
SKIP_DIR_NAMES = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
    ".idea",
    ".gradle",
}

# Binary-ish extensions we skip; hashing them yields noise, not signal.
SKIP_EXTENSIONS = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".jar",
    ".class",
    ".so",
    ".dll",
    ".exe",
    ".woff",
    ".woff2",
    ".ttf",
}

MAX_FILE_BYTES = 2 * 1024 * 1024


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    digest: str


def resolve_salt(explicit: Optional[str]) -> str:
    """Resolve the salt used for digesting candidate tokens.

    The salt is not a secret in the cryptographic sense; it prevents trivial
    rainbow-table reversal of the digest blocklist. It is injectable so tests
    are deterministic.
    """
    if explicit:
        return explicit
    env_value = os.environ.get(DEFAULT_SALT_ENV)
    if env_value:
        return env_value
    return DEFAULT_SALT_FALLBACK


def digest_token(token: str, salt: str) -> str:
    """Return the salted SHA-256 hex digest of a candidate token."""
    payload = f"{salt}:{token}".encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def load_blocklist(path: Path) -> Set[str]:
    """Load a JSON blocklist of salted digests.

    Expected shape: {"salt": "...", "digests": ["<hex>", ...]}
    Only digests are ever stored; plaintext names must never appear here.
    """
    if not path.exists():
        raise FileNotFoundError(f"blocklist not found: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    digests = raw.get("digests")
    if not isinstance(digests, list) or not all(isinstance(d, str) for d in digests):
        raise ValueError(f"blocklist malformed (missing 'digests' list): {path}")
    normalized = {d.strip().lower() for d in digests if d.strip()}
    for d in normalized:
        if len(d) != 64 or any(c not in "0123456789abcdef" for c in d):
            raise ValueError(f"blocklist contains a non-SHA-256 digest: {d!r}")
    return normalized


def iter_files(root: Path) -> Iterator[Path]:
    """Yield scannable files under root, skipping vendored/binary noise."""
    if root.is_file():
        yield root
        return
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
        for name in filenames:
            candidate = Path(dirpath) / name
            if candidate.suffix.lower() in SKIP_EXTENSIONS:
                continue
            yield candidate


def scan_file(path: Path, blocklist: Set[str], salt: str) -> List[Finding]:
    """Scan a single file, returning findings for blocked tokens."""
    try:
        if path.stat().st_size > MAX_FILE_BYTES:
            return []
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return []

    findings: List[Finding] = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            token = match.group(0)
            if digest_token(token, salt) in blocklist:
                findings.append(Finding(path=str(path), line=lineno, digest=digest_token(token, salt)))
    return findings


def scan_targets(targets: Sequence[Path], blocklist: Set[str], salt: str) -> Tuple[List[Finding], int]:
    """Scan all targets. Returns (findings, scanned_file_count).

    A missing target is a hard failure: an unverifiable scan must never pass.
    """
    findings: List[Finding] = []
    scanned = 0
    for target in targets:
        if not target.exists():
            raise FileNotFoundError(f"scan target does not exist: {target}")
        for file_path in iter_files(target):
            scanned += 1
            findings.extend(scan_file(file_path, blocklist, salt))
    return findings, scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument(
        "--blocklist",
        type=Path,
        default=Path(__file__).resolve().parent / "entity_blocklist.json",
        help="Path to the JSON blocklist of salted SHA-256 digests",
    )
    parser.add_argument(
        "--salt",
        default=None,
        help=f"Salt for digesting candidate tokens (default: ${DEFAULT_SALT_ENV} or built-in fallback)",
    )
    parser.add_argument(
        "targets",
        nargs="*",
        type=Path,
        help="Files or directories to scan (default: repository root)",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    salt = resolve_salt(args.salt)
    try:
        blocklist = load_blocklist(args.blocklist)
    except (FileNotFoundError, ValueError) as exc:
        print(f"entity_leak_guard: ERROR: {exc}", file=sys.stderr)
        return 2

    targets: Sequence[Path] = args.targets or [Path.cwd()]
    try:
        findings, scanned = scan_targets(targets, blocklist, salt)
    except FileNotFoundError as exc:
        print(f"entity_leak_guard: ERROR: {exc}", file=sys.stderr)
        return 2

    if findings:
        for finding in findings:
            print(f"LEAK {finding.path}:{finding.line} digest={finding.digest}", file=sys.stderr)
        print(
            f"entity_leak_guard: FAILED - {len(findings)} blocked token(s) in {scanned} scanned artifact(s)",
            file=sys.stderr,
        )
        return 1

    print(f"entity_leak_guard: OK - scanned {scanned} artifact(s), 0 blocked tokens")
    return 0


if __name__ == "__main__":
    sys.exit(main())
