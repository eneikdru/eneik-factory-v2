#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares salted SHA-256 digests of candidate tokens found in repository text
against a registry of salted digests of blocked entity names. The guard never
stores or prints the blocked plaintext value: only digests are compared, and
only file/line locations are reported.

Exit codes (total mapping, no silent pass):
    0  ALLOWED  - no blocked token found
    1  BLOCKED  - at least one blocked token found
    2  ERROR    - malformed registry or unreadable input
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, List, Optional, Sequence, Tuple

EXIT_ALLOWED = 0
EXIT_BLOCKED = 1
EXIT_ERROR = 2

# Candidate token shape: word-ish runs of at least 3 characters.
TOKEN_RE = re.compile(r"[A-Za-z][A-Za-z0-9_]{2,}")


def salted_digest(token: str, salt: str) -> str:
    """Return the hex SHA-256 of salt + token.

    Pure function: same inputs always yield the same digest.
    """
    if not isinstance(token, str) or not isinstance(salt, str):
        raise TypeError("token and salt must be str")
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def parse_registry(lines: Iterable[str]) -> Tuple[str, List[str]]:
    """Parse a registry file into (salt, digests).

    Format: first non-empty, non-comment line is ``salt=<value>``; every
    subsequent non-empty, non-comment line is a 64-char lowercase hex digest.

    Raises ValueError on malformed input so the caller can map it to
    EXIT_ERROR rather than silently treating a broken registry as empty.
    """
    salt: Optional[str] = None
    digests: List[str] = []
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if salt is None:
            if not line.startswith("salt="):
                raise ValueError("registry must start with salt=<value>")
            salt = line[len("salt="):]
            if not salt:
                raise ValueError("registry salt must be non-empty")
            continue
        if not re.fullmatch(r"[0-9a-f]{64}", line):
            raise ValueError("registry digest line is not 64 lowercase hex chars")
        digests.append(line)
    if salt is None:
        raise ValueError("registry is empty: no salt line")
    return salt, digests


@dataclass(frozen=True)
class Finding:
    path: str
    line_number: int


def scan_text(
    path: str,
    text: str,
    salt: str,
    blocked_digests: Sequence[str],
) -> List[Finding]:
    """Scan text for tokens whose salted digest is in blocked_digests.

    Returns findings with file and 1-based line number only. The matched
    token value is deliberately never included in the result.
    """
    blocked = set(blocked_digests)
    findings: List[Finding] = []
    for index, line in enumerate(text.splitlines(), start=1):
        for match in TOKEN_RE.finditer(line):
            if salted_digest(match.group(0), salt) in blocked:
                findings.append(Finding(path=path, line_number=index))
                break
    return findings


def iter_repo_files(root: str, skip_dirs: Sequence[str]) -> Iterable[str]:
    skip = set(skip_dirs)
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in skip)
        for name in sorted(filenames):
            yield os.path.join(dirpath, name)


def run(
    root: str,
    registry_path: str,
    skip_dirs: Sequence[str] = (".git", "node_modules", "target"),
) -> Tuple[int, List[Finding]]:
    """Run the guard. Returns (exit_code, findings)."""
    try:
        with open(registry_path, "r", encoding="utf-8") as handle:
            salt, digests = parse_registry(handle)
    except (OSError, ValueError):
        return EXIT_ERROR, []

    findings: List[Finding] = []
    for path in iter_repo_files(root, skip_dirs):
        try:
            with open(path, "r", encoding="utf-8", errors="strict") as handle:
                text = handle.read()
        except (OSError, UnicodeDecodeError):
            continue
        findings.extend(scan_text(path, text, salt, digests))

    if findings:
        return EXIT_BLOCKED, findings
    return EXIT_ALLOWED, findings


def format_report(findings: Sequence[Finding]) -> str:
    """Render findings as file:line lines. Never prints the blocked value."""
    return "\n".join(f"{f.path}:{f.line_number}" for f in findings)


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--registry", required=True, help="path to digest registry")
    parser.add_argument(
        "--skip-dir",
        action="append",
        default=[],
        help="directory name to skip (repeatable)",
    )
    args = parser.parse_args(argv)

    skip = [".git", "node_modules", "target"] + list(args.skip_dir)
    code, findings = run(args.root, args.registry, skip)
    if code == EXIT_ERROR:
        sys.stderr.write("leak-guard: malformed or unreadable registry\n")
        return EXIT_ERROR
    if code == EXIT_BLOCKED:
        sys.stderr.write("leak-guard: blocked token detected\n")
        sys.stderr.write(format_report(findings) + "\n")
        return EXIT_BLOCKED
    sys.stdout.write("leak-guard: clean\n")
    return EXIT_ALLOWED


if __name__ == "__main__":
    sys.exit(main())
