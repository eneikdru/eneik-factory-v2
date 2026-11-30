"""Blind SHA-256 entity leak guard.

Compares salted SHA-256 digests of candidate tokens against a set of
pre-computed salted digests of blocked entity names. The guard never needs
the plaintext blocked names at check time, and never prints a blocked value
in its output - only the offending file and line number.

Exit-code mapping (stable contract, asserted by tests):
    0  -> clean, no leak found
    1  -> leak detected
    2  -> usage / configuration error (e.g. missing digest file)
"""

from __future__ import annotations

import hashlib
import os
from dataclasses import dataclass
from typing import Iterable, List, Optional, Sequence

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_USAGE = 2

DEFAULT_SALT = "eneik-blind-guard-v1"


@dataclass(frozen=True)
class Finding:
    """A single leak finding. Deliberately carries no plaintext value."""

    path: str
    line_number: int
    digest: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: blocked entity token detected"


class GuardConfigError(Exception):
    """Raised when the guard cannot be configured (maps to EXIT_USAGE)."""


def digest_token(token: str, salt: str = DEFAULT_SALT) -> str:
    """Return the hex salted SHA-256 digest of a token."""
    if not isinstance(token, str):
        raise TypeError("token must be a string")
    payload = (salt + "\x00" + token).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def load_blocked_digests(path: str) -> List[str]:
    """Load blocked digests from a file, one hex digest per line.

    Blank lines and lines starting with '#' are ignored. Malformed lines
    (not 64 hex characters) are skipped rather than aborting the whole load,
    so a partially corrupted digest file still yields a usable guard.
    """
    if not os.path.isfile(path):
        raise GuardConfigError(f"digest file not found: {path}")
    digests: List[str] = []
    with open(path, "r", encoding="utf-8") as handle:
        for raw in handle:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            if _is_hex_digest(line):
                digests.append(line.lower())
            # malformed lines are intentionally skipped
    return digests


def _is_hex_digest(value: str) -> bool:
    if len(value) != 64:
        return False
    try:
        int(value, 16)
    except ValueError:
        return False
    return True


def scan_lines(
    path: str,
    lines: Iterable[str],
    blocked_digests: Sequence[str],
    salt: str = DEFAULT_SALT,
) -> List[Finding]:
    """Scan already-split lines for blocked tokens.

    A line is tokenised on whitespace and common punctuation so that an
    injected token embedded in surrounding text is still detected.
    """
    blocked = {d.lower() for d in blocked_digests}
    findings: List[Finding] = []
    for index, line in enumerate(lines, start=1):
        for token in _tokenise(line):
            digest = digest_token(token, salt=salt)
            if digest in blocked:
                findings.append(Finding(path=path, line_number=index, digest=digest))
                break
    return findings


def _tokenise(line: str) -> List[str]:
    tokens: List[str] = []
    current: List[str] = []
    for char in line:
        if char.isalnum() or char in ("-", "_"):
            current.append(char)
        else:
            if current:
                tokens.append("".join(current))
                current = []
    if current:
        tokens.append("".join(current))
    return tokens


def scan_file(
    path: str,
    blocked_digests: Sequence[str],
    salt: str = DEFAULT_SALT,
) -> List[Finding]:
    """Scan a single file for blocked tokens."""
    with open(path, "r", encoding="utf-8", errors="replace") as handle:
        return scan_lines(path, handle, blocked_digests, salt=salt)


def scan_paths(
    paths: Sequence[str],
    blocked_digests: Sequence[str],
    salt: str = DEFAULT_SALT,
) -> List[Finding]:
    """Scan a list of file paths, returning all findings."""
    findings: List[Finding] = []
    for path in paths:
        findings.extend(scan_file(path, blocked_digests, salt=salt))
    return findings


def exit_code_for(findings: Sequence[Finding]) -> int:
    """Map a finding list to the stable exit-code contract."""
    return EXIT_LEAK if findings else EXIT_CLEAN


def main(argv: Optional[Sequence[str]] = None) -> int:
    """CLI entry point. Prints findings without ever printing blocked values."""
    import sys

    args = list(sys.argv[1:] if argv is None else argv)
    if len(args) < 2:
        sys.stderr.write("usage: entity_leak_guard.py <digest-file> <path> [<path> ...]\n")
        return EXIT_USAGE
    digest_file, targets = args[0], args[1:]
    try:
        blocked = load_blocked_digests(digest_file)
    except GuardConfigError as exc:
        sys.stderr.write(f"error: {exc}\n")
        return EXIT_USAGE
    findings = scan_paths(targets, blocked)
    for finding in findings:
        sys.stdout.write(finding.render() + "\n")
    return exit_code_for(findings)


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
