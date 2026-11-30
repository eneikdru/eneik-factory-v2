#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository text files for tokens whose salted SHA-256 digest matches a
blocked digest set. The guard never stores or prints the blocked plaintext:
reports contain only the offending file path and line number.

Exit codes (mapped deterministically, see EXIT_* constants):
  0  clean            - no blocked token found
  1  leak             - at least one blocked token found
  2  usage/config     - bad arguments or unreadable blocklist
  3  malformed input  - blocklist contains a malformed line
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_USAGE = 2
EXIT_MALFORMED = 3

DEFAULT_SALT = "eneik-anonymisation-v1"
DEFAULT_EXTENSIONS = (".py", ".md", ".txt", ".json", ".yml", ".yaml", ".java", ".properties")
SKIP_DIRS = {".git", "node_modules", "target", "build", "dist", ".eneik", "__pycache__"}


@dataclass(frozen=True)
class Finding:
    """A leak finding. Deliberately carries no plaintext token."""

    path: str
    line: int

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked entity token detected"


class MalformedBlocklistError(ValueError):
    """Raised when a blocklist line is not a valid 64-char hex digest."""


def salted_digest(token: str, salt: str = DEFAULT_SALT) -> str:
    """Return the lowercase hex SHA-256 of salt + token.

    The salt is prepended so that a bare digest of a common word cannot be
    rainbow-tabled back to the plaintext.
    """
    if token is None:
        raise ValueError("token must not be None")
    payload = (salt + token).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def parse_blocklist(lines: Iterable[str]) -> Set[str]:
    """Parse blocklist lines into a set of digests.

    Blank lines and lines starting with '#' are ignored. Any other line that is
    not exactly 64 hexadecimal characters raises MalformedBlocklistError.
    """
    digests: Set[str] = set()
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if len(line) != 64 or any(c not in "0123456789abcdefABCDEF" for c in line):
            raise MalformedBlocklistError("blocklist line is not a 64-char hex digest")
        digests.add(line.lower())
    return digests


def load_blocklist(path: str) -> Set[str]:
    with open(path, "r", encoding="utf-8") as handle:
        return parse_blocklist(handle)


def iter_candidate_files(root: str, extensions: Sequence[str] = DEFAULT_EXTENSIONS) -> Iterator[str]:
    """Yield file paths under root with an allowed extension, skipping vendored dirs."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for name in sorted(filenames):
            if name.endswith(tuple(extensions)):
                yield os.path.join(dirpath, name)


def scan_text(text: str, digests: Set[str], salt: str = DEFAULT_SALT) -> List[int]:
    """Return 1-based line numbers whose whitespace-delimited tokens match a digest."""
    hits: List[int] = []
    for index, line in enumerate(text.splitlines(), start=1):
        for token in line.split():
            if salted_digest(token, salt) in digests:
                hits.append(index)
                break
    return hits


def scan_paths(root: str, digests: Set[str], salt: str = DEFAULT_SALT,
               extensions: Sequence[str] = DEFAULT_EXTENSIONS) -> List[Finding]:
    findings: List[Finding] = []
    for path in iter_candidate_files(root, extensions):
        try:
            with open(path, "r", encoding="utf-8", errors="replace") as handle:
                text = handle.read()
        except OSError:
            continue
        for line_no in scan_text(text, digests, salt):
            findings.append(Finding(path=os.path.relpath(path, root), line=line_no))
    return findings


def exit_code_for(findings: Sequence[Finding]) -> int:
    return EXIT_LEAK if findings else EXIT_CLEAN


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--blocklist", required=True, help="path to digest blocklist")
    parser.add_argument("--salt", default=DEFAULT_SALT, help="digest salt")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        digests = load_blocklist(args.blocklist)
    except MalformedBlocklistError:
        print("entity_leak_guard: malformed blocklist", file=sys.stderr)
        return EXIT_MALFORMED
    except OSError:
        print("entity_leak_guard: cannot read blocklist", file=sys.stderr)
        return EXIT_USAGE

    findings = scan_paths(args.root, digests, args.salt)
    for finding in findings:
        print(finding.render(), file=sys.stderr)
    return exit_code_for(findings)


if __name__ == "__main__":
    sys.exit(main())
