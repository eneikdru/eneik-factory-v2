#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares salted SHA-256 digests of candidate tokens found in a file against a
registry of salted digests of blocked entity names. The guard never holds or
prints the plaintext blocked value: only digests are compared, and only the
file path plus line number are reported.

Exit codes:
    0 - clean, no blocked token found
    1 - leak detected (blocked token matched)
    2 - usage / configuration error (missing registry, unreadable file)
"""

from __future__ import annotations

import argparse
import hashlib
import re
import sys
from dataclasses import dataclass
from typing import Iterable, List, Optional, Sequence

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_USAGE = 2

# A candidate token is a run of word characters, optionally joined by hyphens
# or underscores. This is deliberately permissive: the guard's job is to catch
# a leak, not to be a lexer.
TOKEN_RE = re.compile(r"[A-Za-z0-9][A-Za-z0-9_-]*")


@dataclass(frozen=True)
class Finding:
    """A single leak finding. Never carries the plaintext blocked value."""

    path: str
    line_number: int
    digest: str


class RegistryError(Exception):
    """Raised when the digest registry cannot be read or is malformed."""


def salted_digest(token: str, salt: str) -> str:
    """Return the hex SHA-256 digest of ``salt`` + ``token``.

    The salt is prepended so that a digest cannot be reversed with a public
    rainbow table of entity names.
    """
    if not isinstance(token, str) or not isinstance(salt, str):
        raise TypeError("token and salt must be strings")
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def load_registry(lines: Iterable[str], salt: str) -> frozenset[str]:
    """Parse registry lines into a set of salted digests.

    Blank lines and lines starting with ``#`` are ignored. A line that is not a
    64-character lowercase hex digest is malformed and raises RegistryError so
    that a corrupt registry fails loudly instead of silently allowing leaks.
    """
    digests = set()
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if not re.fullmatch(r"[0-9a-f]{64}", line):
            raise RegistryError("malformed registry line: expected 64 hex chars")
        digests.add(line)
    return frozenset(digests)


def scan_text(
    text: str,
    path: str,
    registry: frozenset[str],
    salt: str,
) -> List[Finding]:
    """Scan ``text`` line by line and return findings for blocked tokens."""
    findings: List[Finding] = []
    for index, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            digest = salted_digest(match.group(0), salt)
            if digest in registry:
                findings.append(Finding(path=path, line_number=index, digest=digest))
    return findings


def scan_file(
    path: str,
    registry: frozenset[str],
    salt: str,
) -> List[Finding]:
    """Read ``path`` and return findings. Raises RegistryError if unreadable."""
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            text = handle.read()
    except OSError as exc:
        raise RegistryError(f"cannot read {path}: {exc.strerror}") from exc
    return scan_text(text, path, registry, salt)


def exit_code_for(findings: Sequence[Finding]) -> int:
    """Map findings to the process exit code."""
    return EXIT_LEAK if findings else EXIT_CLEAN


def format_report(findings: Sequence[Finding]) -> str:
    """Render findings as ``path:line`` lines. Never prints the blocked value."""
    return "\n".join(f"{f.path}:{f.line_number}" for f in findings)


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--registry", required=True, help="path to digest registry")
    parser.add_argument("--salt", required=True, help="salt used to derive digests")
    parser.add_argument("paths", nargs="+", help="files to scan")
    args = parser.parse_args(argv)

    try:
        with open(args.registry, "r", encoding="utf-8") as handle:
            registry = load_registry(handle, args.salt)
    except OSError as exc:
        print(f"entity_leak_guard: cannot read registry: {exc.strerror}", file=sys.stderr)
        return EXIT_USAGE
    except RegistryError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return EXIT_USAGE

    findings: List[Finding] = []
    try:
        for path in args.paths:
            findings.extend(scan_file(path, registry, args.salt))
    except RegistryError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return EXIT_USAGE

    if findings:
        print("entity_leak_guard: blocked entity detected", file=sys.stderr)
        print(format_report(findings), file=sys.stderr)
        return exit_code_for(findings)

    return EXIT_CLEAN


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
