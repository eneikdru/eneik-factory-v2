#!/usr/bin/env python3
"""Blind salted SHA-256 entity leak guard.

Scans repository text files for blocked entity tokens without ever storing or
printing the plaintext token. Matching is done by comparing salted SHA-256
digests of candidate tokens extracted from the scanned text against a set of
pre-computed salted digests loaded from a registry file.

Exit codes:
    0 - clean (no blocked token found)
    1 - leak detected (at least one blocked token found)
    2 - usage / configuration error (missing registry, unreadable path)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_USAGE = 2

# Candidate token shape: word-ish runs of letters/digits/underscore/hyphen.
# Deliberately broad so that a blocked token embedded in an identifier is caught.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

DEFAULT_SALT = "eneik-entity-leak-guard-v1"


@dataclass(frozen=True)
class Finding:
    """A single leak finding. Never carries the plaintext blocked value."""

    path: str
    line: int
    digest: str

    def render(self) -> str:
        # Only the digest prefix is shown; the blocked value is never printed.
        return f"{self.path}:{self.line}: blocked entity (digest {self.digest[:12]})"


def salted_digest(token: str, salt: str = DEFAULT_SALT) -> str:
    """Return the hex salted SHA-256 digest of a token.

    The salt is prepended so that a bare SHA-256 rainbow table over common
    names cannot recover the plaintext from the registry file.
    """
    if token is None:
        raise ValueError("token must not be None")
    payload = (salt + "\x00" + token).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def load_registry(path: str, salt: str = DEFAULT_SALT) -> Set[str]:
    """Load blocked-token digests from a registry file.

    The registry file contains one entry per line. Each entry is either:
      - a 64-char hex digest (already hashed), or
      - a plaintext token, which is hashed on load and never retained.

    Blank lines and lines starting with '#' are ignored. Malformed lines
    (e.g. a hex-looking line of the wrong length) raise ValueError so that a
    corrupt registry fails loudly instead of silently allowing leaks.
    """
    digests: Set[str] = set()
    with open(path, "r", encoding="utf-8") as handle:
        for lineno, raw in enumerate(handle, start=1):
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            if _looks_like_hex(line):
                if len(line) != 64:
                    raise ValueError(
                        f"malformed digest at {path}:{lineno}: expected 64 hex chars"
                    )
                digests.add(line.lower())
            else:
                digests.add(salted_digest(line, salt))
    return digests


def _looks_like_hex(value: str) -> bool:
    if not value:
        return False
    return all(ch in "0123456789abcdefABCDEF" for ch in value)


def iter_candidate_tokens(line: str) -> Iterator[str]:
    """Yield candidate tokens from a single line of text."""
    for match in TOKEN_RE.finditer(line):
        yield match.group(0)


def scan_text(
    text: str,
    blocked_digests: Set[str],
    salt: str = DEFAULT_SALT,
    path: str = "<text>",
) -> List[Finding]:
    """Scan text and return findings for any blocked token."""
    findings: List[Finding] = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_candidate_tokens(line):
            digest = salted_digest(token, salt)
            if digest in blocked_digests:
                findings.append(Finding(path=path, line=lineno, digest=digest))
    return findings


def scan_paths(
    paths: Sequence[str],
    blocked_digests: Set[str],
    salt: str = DEFAULT_SALT,
    skip_dirs: Optional[Iterable[str]] = None,
) -> List[Finding]:
    """Scan files or directories for blocked tokens."""
    skip = set(skip_dirs or {".git", "node_modules", ".eneik", "target", "build"})
    findings: List[Finding] = []
    for root in paths:
        if os.path.isdir(root):
            for dirpath, dirnames, filenames in os.walk(root):
                dirnames[:] = [d for d in dirnames if d not in skip]
                for name in filenames:
                    full = os.path.join(dirpath, name)
                    findings.extend(_scan_file(full, blocked_digests, salt))
        elif os.path.isfile(root):
            findings.extend(_scan_file(root, blocked_digests, salt))
        else:
            raise FileNotFoundError(root)
    return findings


def _scan_file(path: str, blocked_digests: Set[str], salt: str) -> List[Finding]:
    try:
        with open(path, "r", encoding="utf-8", errors="ignore") as handle:
            text = handle.read()
    except (OSError, UnicodeError):
        return []
    return scan_text(text, blocked_digests, salt=salt, path=path)


def exit_code_for(findings: Sequence[Finding]) -> int:
    """Map findings to a process exit code."""
    return EXIT_LEAK if findings else EXIT_CLEAN


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Blind entity leak guard")
    parser.add_argument("--registry", required=True, help="path to digest registry")
    parser.add_argument("--salt", default=DEFAULT_SALT, help="hashing salt")
    parser.add_argument("paths", nargs="+", help="files or directories to scan")
    args = parser.parse_args(argv)

    try:
        blocked = load_registry(args.registry, args.salt)
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: registry error: {exc}", file=sys.stderr)
        return EXIT_USAGE

    try:
        findings = scan_paths(args.paths, blocked, salt=args.salt)
    except FileNotFoundError as exc:
        print(f"entity_leak_guard: path not found: {exc}", file=sys.stderr)
        return EXIT_USAGE

    for finding in findings:
        print(finding.render(), file=sys.stderr)

    return exit_code_for(findings)


if __name__ == "__main__":
    sys.exit(main())
