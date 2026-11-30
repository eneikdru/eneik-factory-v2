#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

The guard never stores or prints plaintext blocked entity names. The blocklist
holds only salted SHA-256 digests; scanning tokenizes candidate identifiers and
compares their salted digests against the blocklist. A hit reports the file and
line (never the matched plaintext) and exits non-zero.

Exit codes:
  0 - clean scan
  1 - leak(s) detected
  2 - usage / missing scan target (fail loudly, never silently pass)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, Sequence

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_BLOCKLIST = Path(__file__).with_name("entity_blocklist.sha256")

# Identifier-ish tokens: letters, digits, underscore, hyphen. Case-insensitive.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

SKIP_DIR_NAMES = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "venv",
    "__pycache__",
}

TEXT_SUFFIXES = {
    ".py",
    ".java",
    ".kt",
    ".js",
    ".ts",
    ".svelte",
    ".json",
    ".yml",
    ".yaml",
    ".md",
    ".txt",
    ".properties",
    ".xml",
    ".sql",
    ".sh",
    ".toml",
    ".cfg",
    ".ini",
    ".env",
}


@dataclass(frozen=True)
class Finding:
    path: str
    line: int


class GuardError(Exception):
    """Raised for configuration or target problems that must fail loudly."""


class SaltProvider:
    """Injectable salt source so tests can supply a fixed, reproducible salt."""

    def __init__(self, salt: str | None = None) -> None:
        if salt is None:
            salt = os.environ.get(DEFAULT_SALT_ENV)
        if not salt:
            raise GuardError(
                f"missing salt: set {DEFAULT_SALT_ENV} or pass --salt; "
                "refusing to run without a salt"
            )
        self._salt = salt.encode("utf-8")

    def digest(self, token: str) -> str:
        return hashlib.sha256(self._salt + token.lower().encode("utf-8")).hexdigest()


class Blocklist:
    """Salted SHA-256 digest blocklist. Holds no plaintext names."""

    def __init__(self, digests: Iterable[str]) -> None:
        self._digests = frozenset(d.strip().lower() for d in digests if d.strip())

    @classmethod
    def load(cls, path: Path) -> "Blocklist":
        if not path.exists():
            raise GuardError(f"blocklist not found: {path}")
        lines = path.read_text(encoding="utf-8").splitlines()
        digests = [ln for ln in lines if ln and not ln.startswith("#")]
        if not digests:
            raise GuardError(f"blocklist is empty: {path}")
        return cls(digests)

    def __contains__(self, digest: str) -> bool:
        return digest in self._digests

    def __len__(self) -> int:
        return len(self._digests)


def iter_scan_files(target: Path) -> Iterator[Path]:
    if not target.exists():
        raise GuardError(f"scan target does not exist: {target}")
    if target.is_file():
        yield target
        return
    for root, dirs, files in os.walk(target):
        dirs[:] = [d for d in dirs if d not in SKIP_DIR_NAMES]
        for name in files:
            path = Path(root) / name
            if path.suffix.lower() in TEXT_SUFFIXES or path.name == ".env":
                yield path


def scan_file(path: Path, blocklist: Blocklist, salt: SaltProvider) -> list[Finding]:
    findings: list[Finding] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError as exc:
        raise GuardError(f"cannot read {path}: {exc}") from exc
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            if salt.digest(token) in blocklist:
                findings.append(Finding(path=str(path), line=lineno))
                break
    return findings


def run(targets: Sequence[Path], blocklist: Blocklist, salt: SaltProvider) -> tuple[list[Finding], int]:
    findings: list[Finding] = []
    scanned = 0
    for target in targets:
        for path in iter_scan_files(target):
            scanned += 1
            findings.extend(scan_file(path, blocklist, salt))
    return findings, scanned


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("targets", nargs="+", help="files or directories to scan")
    parser.add_argument("--blocklist", type=Path, default=DEFAULT_BLOCKLIST)
    parser.add_argument("--salt", default=None, help="salt (defaults to env var)")
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        salt = SaltProvider(args.salt)
        blocklist = Blocklist.load(args.blocklist)
        findings, scanned = run([Path(t) for t in args.targets], blocklist, salt)
    except GuardError as exc:
        print(f"entity_leak_guard: ERROR: {exc}", file=sys.stderr)
        return 2

    if findings:
        for finding in findings:
            print(f"LEAK {finding.path}:{finding.line}", file=sys.stderr)
        print(
            f"entity_leak_guard: {len(findings)} leak(s) in {scanned} artifact(s)",
            file=sys.stderr,
        )
        return 1

    print(
        f"entity_leak_guard: clean - scanned {scanned} artifact(s), "
        f"{len(blocklist)} digest(s) checked"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
