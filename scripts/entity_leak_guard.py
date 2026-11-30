#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans a repository tree for real entity names that must never appear in code,
prompts, logs or context. Matching is done on salted SHA-256 digests so the
blocked values themselves are never stored in plaintext in this repository and
are never printed in output.

Exit codes (deterministic, part of the public contract):
    0  clean  - no blocked token found
    1  leak   - at least one blocked token found
    2  error  - usage / IO / configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Optional, Sequence, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_ERROR = 2

DEFAULT_SALT = "eneik-entity-leak-guard-v1"

# Directories that are never scanned.
SKIP_DIRS = {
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

# Binary-ish extensions that are skipped.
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
    ".woff",
    ".woff2",
    ".ttf",
}


@dataclass(frozen=True)
class Finding:
    """A single leak finding. Never carries the blocked plaintext value."""

    path: str
    line_number: int
    digest_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: blocked entity (sha256:{self.digest_prefix})"


@dataclass(frozen=True)
class ScanResult:
    findings: Tuple[Finding, ...]
    scanned_files: int

    @property
    def clean(self) -> bool:
        return not self.findings

    def exit_code(self) -> int:
        return EXIT_CLEAN if self.clean else EXIT_LEAK


class GuardConfigError(Exception):
    """Raised when the guard configuration is unusable."""


# ---------------------------------------------------------------------------
# Pure logic
# ---------------------------------------------------------------------------


def normalise_token(token: str) -> str:
    """Normalise a token before hashing.

    Case-folding and whitespace trimming make the guard robust against trivial
    obfuscation while keeping the digest deterministic.
    """
    return token.strip().casefold()



def salted_digest(token: str, salt: str = DEFAULT_SALT) -> str:
    """Return the hex SHA-256 digest of ``salt + normalised token``."""
    if not isinstance(token, str):
        raise GuardConfigError("token must be a string")
    if not isinstance(salt, str) or not salt:
        raise GuardConfigError("salt must be a non-empty string")
    payload = (salt + normalise_token(token)).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()



def parse_blocked_digests(raw_lines: Iterable[str]) -> Tuple[str, ...]:
    """Parse a digest list file.

    Blank lines and lines starting with ``#`` are ignored. Malformed lines
    (anything that is not a 64-character lowercase hex digest) raise
    :class:`GuardConfigError` so a broken config fails loudly instead of
    silently disabling the guard.
    """
    digests: List[str] = []
    for index, raw in enumerate(raw_lines, start=1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        candidate = line.lower()
        if len(candidate) != 64 or any(c not in "0123456789abcdef" for c in candidate):
            raise GuardConfigError(
                f"malformed digest on line {index}: expected 64 hex characters"
            )
        digests.append(candidate)
    return tuple(digests)



def line_matches(line: str, blocked_digests: Sequence[str], salt: str = DEFAULT_SALT) -> Optional[str]:
    """Return the matching digest if ``line`` contains a blocked token.

    The line is split into candidate tokens on whitespace and common
    punctuation so that a blocked entity embedded in a sentence is still
    detected. Returns ``None`` when nothing matches.
    """
    if not blocked_digests:
        return None
    blocked = set(blocked_digests)
    for candidate in _candidate_tokens(line):
        if salted_digest(candidate, salt) in blocked:
            return salted_digest(candidate, salt)
    return None



def _candidate_tokens(line: str) -> Iterator[str]:
    """Yield normalised candidate tokens from a line of text."""
    separators = set(" \t\r\n,.;:!?()[]{}<>\"'`/\\|=+-*&^%$#@~")
    current: List[str] = []
    for char in line:
        if char in separators:
            if current:
                token = "".join(current)
                if token:
                    yield token
                current = []
        else:
            current.append(char)
    if current:
        token = "".join(current)
        if token:
            yield token



def scan_text(
    text: str,
    path: str,
    blocked_digests: Sequence[str],
    salt: str = DEFAULT_SALT,
) -> List[Finding]:
    """Scan in-memory text and return findings (pure, no IO)."""
    findings: List[Finding] = []
    for line_number, line in enumerate(text.splitlines(), start=1):
        digest = line_matches(line, blocked_digests, salt)
        if digest is not None:
            findings.append(Finding(path=path, line_number=line_number, digest_prefix=digest[:12]))
    return findings



def should_skip_path(path: str) -> bool:
    """Return True when a path must not be scanned."""
    parts = path.replace(os.sep, "/").split("/")
    if any(part in SKIP_DIRS for part in parts):
        return True
    _, ext = os.path.splitext(path)
    return ext.lower() in SKIP_EXTENSIONS



def iter_files(root: str) -> Iterator[str]:
    """Yield file paths under ``root`` that should be scanned."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for filename in sorted(filenames):
            full = os.path.join(dirpath, filename)
            if should_skip_path(full):
                continue
            yield full



def scan_path(
    root: str,
    blocked_digests: Sequence[str],
    salt: str = DEFAULT_SALT,
) -> ScanResult:
    """Scan a directory tree for blocked tokens."""
    findings: List[Finding] = []
    scanned = 0
    for full_path in iter_files(root):
        try:
            with open(full_path, "r", encoding="utf-8", errors="ignore") as handle:
                text = handle.read()
        except OSError as exc:
            raise GuardConfigError(f"cannot read {full_path}: {exc}") from exc
        scanned += 1
        rel = os.path.relpath(full_path, root)
        findings.extend(scan_text(text, rel, blocked_digests, salt))
    return ScanResult(findings=tuple(findings), scanned_files=scanned)


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard.py",
        description="Blind SHA-256 entity leak guard.",
    )
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument(
        "--blocked",
        required=True,
        help="file containing one salted SHA-256 digest per line",
    )
    parser.add_argument("--salt", default=DEFAULT_SALT, help="salt used for digests")
    parser.add_argument(
        "--quiet",
        action="store_true",
        help="suppress per-finding output (exit code only)",
    )
    return parser



def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    try:
        with open(args.blocked, "r", encoding="utf-8") as handle:
            blocked = parse_blocked_digests(handle.readlines())
    except OSError as exc:
        print(f"entity_leak_guard: cannot read blocked list: {exc}", file=sys.stderr)
        return EXIT_ERROR
    except GuardConfigError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return EXIT_ERROR

    if not blocked:
        print("entity_leak_guard: blocked list is empty", file=sys.stderr)
        return EXIT_ERROR

    try:
        result = scan_path(args.root, blocked, args.salt)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return EXIT_ERROR

    if not args.quiet:
        for finding in result.findings:
            print(finding.render())
        print(
            f"entity_leak_guard: scanned {result.scanned_files} files, "
            f"{len(result.findings)} finding(s)",
            file=sys.stderr,
        )

    return result.exit_code()


if __name__ == "__main__":  # pragma: no cover
    sys.exit(main())
