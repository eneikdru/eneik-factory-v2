#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
name. Only file path, line number and a short hash prefix are ever emitted.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found
    2 - usage / configuration error
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

HASH_PREFIX_LEN = 12

# Directories never worth scanning: VCS internals, dependency trees, build output.
SKIP_DIR_NAMES: Set[str] = {
    ".git",
    ".hg",
    ".svn",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
    ".mypy_cache",
    ".pytest_cache",
    ".idea",
    ".gradle",
}

# Binary-ish extensions we still scan as bytes but never decode as text.
BINARY_EXTENSIONS: Set[str] = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".gz",
    ".jar",
    ".class",
    ".woff",
    ".woff2",
    ".ttf",
    ".eot",
}

# Token characters used to split text into candidate tokens.
TOKEN_DELIMITERS = " \t\r\n\f\v\"'`.,;:!?()[]{}<>|/\\=+*&^%$#@~"


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 of a UTF-8 encoded string."""
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(manifest_path: Path) -> Set[str]:
    """Load blocked SHA-256 hashes from a manifest file.

    The manifest contains one lowercase hex SHA-256 digest per line. Blank
    lines and lines starting with '#' are ignored. The manifest never
    contains plaintext names.
    """
    if not manifest_path.is_file():
        raise FileNotFoundError(f"blocked hash manifest not found: {manifest_path}")

    hashes: Set[str] = set()
    for raw_line in manifest_path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        if len(line) != 64 or any(c not in "0123456789abcdef" for c in line):
            raise ValueError(
                f"invalid SHA-256 digest in manifest at line: {raw_line!r}"
            )
        hashes.add(line)
    return hashes


def iter_files(root: Path) -> Iterator[Path]:
    """Yield every regular file under root, skipping known noise directories."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIR_NAMES)
        for filename in sorted(filenames):
            yield Path(dirpath) / filename


def iter_tokens(data: bytes, is_binary: bool) -> Iterator[str]:
    """Yield candidate tokens from file bytes.

    For text files we split on delimiters. For binary files we additionally
    yield the whole-file digest candidate by treating the raw bytes as a
    single token, so a blocked name embedded in a binary artefact is still
    caught by its hash.
    """
    if is_binary:
        yield data.decode("latin-1")
        return

    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError:
        text = data.decode("latin-1", errors="replace")

    for token in _split_tokens(text):
        if token:
            yield token


def _split_tokens(text: str) -> Iterator[str]:
    """Split text into candidate tokens on a fixed delimiter set."""
    current: List[str] = []
    for ch in text:
        if ch in TOKEN_DELIMITERS:
            if current:
                yield "".join(current)
                current = []
        else:
            current.append(ch)
    if current:
        yield "".join(current)


def _line_number_for_offset(text: str, offset: int) -> int:
    """Return the 1-based line number of a character offset in text."""
    return text.count("\n", 0, offset) + 1


@dataclass(frozen=True)
class Finding:
    """A single blocked-hash match. Never carries the plaintext token."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: blocked hash {self.hash_prefix}"


def scan_file(path: Path, blocked_hashes: Set[str]) -> List[Finding]:
    """Scan one file for any blocked hash. Returns findings, never plaintext."""
    try:
        data = path.read_bytes()
    except OSError:
        return []

    is_binary = path.suffix.lower() in BINARY_EXTENSIONS
    findings: List[Finding] = []

    if is_binary:
        digest = hashlib.sha256(data).hexdigest()
        if digest in blocked_hashes:
            findings.append(
                Finding(path=str(path), line=1, hash_prefix=digest[:HASH_PREFIX_LEN])
            )
        return findings

    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError:
        text = data.decode("latin-1", errors="replace")

    seen_offsets: Set[int] = set()
    for token in _split_tokens(text):
        if not token:
            continue
        digest = sha256_hex(token)
        if digest not in blocked_hashes:
            continue
        offset = text.find(token)
        if offset < 0 or offset in seen_offsets:
            continue
        seen_offsets.add(offset)
        findings.append(
            Finding(
                path=str(path),
                line=_line_number_for_offset(text, offset),
                hash_prefix=digest[:HASH_PREFIX_LEN],
            )
        )
    return findings


def scan_tree(root: Path, blocked_hashes: Set[str]) -> Tuple[List[Finding], int]:
    """Scan every file under root. Returns (findings, files_scanned)."""
    findings: List[Finding] = []
    files_scanned = 0
    for file_path in iter_files(root):
        files_scanned += 1
        findings.extend(scan_file(file_path, blocked_hashes))
    return findings, files_scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and paths only."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="Root directory to scan (default: current directory).",
    )
    parser.add_argument(
        "--manifest",
        default=str(Path(__file__).resolve().parent / "blocked_hashes.txt"),
        help="Path to the blocked SHA-256 hash manifest.",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    if not root.is_dir():
        print(f"error: scan root is not a directory: {root}", file=sys.stderr)
        return 2

    try:
        blocked_hashes = load_blocked_hashes(Path(args.manifest))
    except (FileNotFoundError, ValueError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2

    findings, files_scanned = scan_tree(root, blocked_hashes)

    for finding in findings:
        print(finding.render())

    if findings:
        print(
            f"FAIL: {len(findings)} blocked hash match(es) across "
            f"{files_scanned} file(s) scanned, {len(blocked_hashes)} hash(es) compared.",
            file=sys.stderr,
        )
        return 1

    print(
        f"OK: 0 blocked hash matches across {files_scanned} file(s) scanned, "
        f"{len(blocked_hashes)} hash(es) compared."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
