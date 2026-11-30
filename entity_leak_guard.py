#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Scans repository text files for blocked entity tokens. Tokens are never stored
in plaintext: the registry holds salted SHA-256 digests only, so the guard can
match a candidate token without ever knowing (or printing) the real name.

Exit codes (stable contract, asserted by tests):
    0  clean      - no blocked token found
    1  leak       - at least one blocked token found
    2  malformed  - registry or input could not be parsed
    3  usage      - bad invocation / missing arguments
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from dataclasses import dataclass, field
from typing import Iterable, Iterator, List, Optional, Sequence, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_MALFORMED = 2
EXIT_USAGE = 3

DEFAULT_SALT = "eneik-entity-leak-guard-v1"

# A candidate token is a run of word characters, optionally hyphen-joined.
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_-]*")

# Binary / generated paths that are never scanned.
SKIP_DIRS = {".git", "node_modules", "__pycache__", ".pytest_cache", "target", "build", "dist"}
SKIP_SUFFIXES = {".png", ".jpg", ".jpeg", ".gif", ".ico", ".pdf", ".zip", ".jar", ".class", ".pyc"}


class MalformedRegistryError(ValueError):
    """Raised when the digest registry cannot be parsed."""


@dataclass(frozen=True)
class Finding:
    """A single leak hit. The blocked value itself is deliberately absent."""

    path: str
    line_number: int
    entity_id: str

    def render(self) -> str:
        return f"{self.path}:{self.line_number}: blocked entity {self.entity_id}"


@dataclass
class ScanResult:
    findings: List[Finding] = field(default_factory=list)
    malformed: List[str] = field(default_factory=list)

    @property
    def exit_code(self) -> int:
        if self.malformed:
            return EXIT_MALFORMED
        if self.findings:
            return EXIT_LEAK
        return EXIT_CLEAN


# ---------------------------------------------------------------------------
# Pure hashing / matching logic (unit-test surface)
# ---------------------------------------------------------------------------


def normalize_token(token: str) -> str:
    """Canonical form used on both sides of the comparison."""
    return token.strip().lower()


def digest_token(token: str, salt: str = DEFAULT_SALT) -> str:
    """Return the salted SHA-256 hex digest of a token."""
    if not isinstance(token, str):
        raise TypeError("token must be a string")
    payload = f"{salt}:{normalize_token(token)}".encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def parse_registry(lines: Iterable[str]) -> dict:
    """Parse ``ENT-001 <sha256>`` lines into ``{digest: entity_id}``.

    Blank lines and ``#`` comments are ignored. Any other line that does not
    match the expected shape raises :class:`MalformedRegistryError` - a
    malformed registry must never be treated as an empty (clean) registry.
    """
    registry: dict = {}
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) != 2:
            raise MalformedRegistryError(f"expected '<entity_id> <digest>', got {len(parts)} field(s)")
        entity_id, digest = parts
        if not re.fullmatch(r"ENT-\d{3}", entity_id):
            raise MalformedRegistryError(f"invalid entity id: {entity_id!r}")
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise MalformedRegistryError(f"invalid digest for {entity_id}")
        registry[digest] = entity_id
    return registry


def load_registry(path: str) -> dict:
    try:
        with open(path, "r", encoding="utf-8") as handle:
            return parse_registry(handle)
    except OSError as exc:
        raise MalformedRegistryError(f"cannot read registry: {exc}") from exc


def iter_candidate_tokens(text: str) -> Iterator[str]:
    for match in TOKEN_RE.finditer(text):
        yield match.group(0)


def scan_text(
    text: str,
    registry: dict,
    path: str,
    salt: str = DEFAULT_SALT,
) -> List[Finding]:
    """Return findings for one file's text. Pure: no I/O, no globals."""
    findings: List[Finding] = []
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in iter_candidate_tokens(line):
            entity_id = registry.get(digest_token(token, salt))
            if entity_id is not None:
                findings.append(Finding(path=path, line_number=line_number, entity_id=entity_id))
    return findings


# ---------------------------------------------------------------------------
# Filesystem walking (integration surface)
# ---------------------------------------------------------------------------


def iter_scannable_files(root: str) -> Iterator[str]:
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for filename in sorted(filenames):
            if os.path.splitext(filename)[1].lower() in SKIP_SUFFIXES:
                continue
            yield os.path.join(dirpath, filename)


def scan_paths(root: str, registry: dict, salt: str = DEFAULT_SALT) -> ScanResult:
    result = ScanResult()
    for file_path in iter_scannable_files(root):
        try:
            with open(file_path, "r", encoding="utf-8") as handle:
                text = handle.read()
        except (OSError, UnicodeDecodeError) as exc:
            result.malformed.append(f"{file_path}: {exc}")
            continue
        rel = os.path.relpath(file_path, root)
        result.findings.extend(scan_text(text, registry, rel, salt))
    return result


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--registry", required=True, help="path to the digest registry file")
    parser.add_argument("--root", default=".", help="directory to scan (default: .)")
    parser.add_argument("--salt", default=DEFAULT_SALT, help="salt used for digesting tokens")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    try:
        args = parser.parse_args(argv)
    except SystemExit as exc:  # argparse exits 2 on bad usage; remap to our contract
        return EXIT_USAGE if exc.code != 0 else EXIT_CLEAN

    try:
        registry = load_registry(args.registry)
    except MalformedRegistryError as exc:
        print(f"malformed registry: {exc}", file=sys.stderr)
        return EXIT_MALFORMED

    result = scan_paths(args.root, registry, args.salt)

    for message in result.malformed:
        print(f"malformed input: {message}", file=sys.stderr)
    for finding in result.findings:
        # Only the entity id and location are printed - never the blocked value.
        print(finding.render(), file=sys.stderr)

    if result.exit_code == EXIT_CLEAN:
        print("entity leak guard: clean")
    elif result.exit_code == EXIT_LEAK:
        print(f"entity leak guard: {len(result.findings)} leak(s) detected", file=sys.stderr)
    else:
        print("entity leak guard: malformed input", file=sys.stderr)
    return result.exit_code


if __name__ == "__main__":
    sys.exit(main())
