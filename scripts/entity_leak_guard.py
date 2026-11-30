#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: the blocklist is
loaded as hashes only, and all output is restricted to file path, line
number and a short hash prefix.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found
    2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass, field
from typing import Iterable, Iterator, List, Optional, Sequence, Tuple

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKLIST = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces covered by the single implementation. Each entry is a directory
# (relative to the repo root) whose files are scanned with the same logic.
DEFAULT_SURFACES: Tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context-bundles",
)

SKIP_DIR_NAMES = {
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
    ".eneik",
}

# Token boundary: a blocked name is matched as a whole token, not as a
# substring of a longer identifier. This keeps the guard from flagging
# unrelated identifiers that merely contain a blocked fragment.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]+")


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str


@dataclass
class ScanReport:
    files_scanned: int = 0
    hashes_compared: int = 0
    findings: List[Finding] = field(default_factory=list)

    @property
    def clean(self) -> bool:
        return not self.findings


class BlocklistError(RuntimeError):
    """Raised when the blocklist cannot be loaded or is malformed."""


def sha256_hex(token: str) -> str:
    """Return the lowercase hex SHA-256 of a token."""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> List[str]:
    """Load blocked hashes from a JSON file.

    The file must contain a JSON object with a ``hashes`` array of hex
    strings, or a bare JSON array of hex strings. Plaintext names are never
    accepted here - only hashes.
    """
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except FileNotFoundError as exc:
        raise BlocklistError(f"blocklist not found: {path}") from exc
    except json.JSONDecodeError as exc:
        raise BlocklistError(f"blocklist is not valid JSON: {path}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise BlocklistError("blocklist must be a JSON object or array")

    hashes: List[str] = []
    for entry in raw:
        if not isinstance(entry, str):
            raise BlocklistError("blocklist entries must be strings")
        normalized = entry.strip().lower()
        if len(normalized) != 64 or any(c not in "0123456789abcdef" for c in normalized):
            raise BlocklistError("blocklist entries must be 64-char hex SHA-256 digests")
        hashes.append(normalized)
    return hashes


def iter_files(root: str, surfaces: Sequence[str]) -> Iterator[str]:
    """Yield file paths under the given surfaces, skipping noise directories."""
    for surface in surfaces:
        surface_path = os.path.join(root, surface)
        if not os.path.isdir(surface_path):
            continue
        for dirpath, dirnames, filenames in os.walk(surface_path):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIR_NAMES]
            for name in filenames:
                yield os.path.join(dirpath, name)


def scan_file(path: str, blocked: Sequence[str]) -> Tuple[int, List[Finding]]:
    """Scan a single file. Returns (hashes_compared, findings)."""
    findings: List[Finding] = []
    compared = 0
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for token in TOKEN_RE.findall(line):
                    digest = sha256_hex(token)
                    compared += 1
                    if digest in blocked:
                        findings.append(
                            Finding(
                                path=path,
                                line=lineno,
                                hash_prefix=digest[:HASH_PREFIX_LEN],
                            )
                        )
    except (OSError, UnicodeError):
        # Unreadable files are skipped rather than aborting the whole scan;
        # the guard's job is detection, not filesystem repair.
        return compared, findings
    return compared, findings


def scan(root: str, blocked: Sequence[str], surfaces: Sequence[str]) -> ScanReport:
    """Scan all surfaces under ``root`` for blocked hashes."""
    blocked_set = set(blocked)
    report = ScanReport()
    for path in iter_files(root, surfaces):
        report.files_scanned += 1
        compared, findings = scan_file(path, blocked_set)
        report.hashes_compared += compared
        report.findings.extend(findings)
    return report


def format_report(report: ScanReport, root: str) -> str:
    """Render a report containing only paths, line numbers and hash prefixes."""
    lines: List[str] = []
    for finding in report.findings:
        rel = os.path.relpath(finding.path, root)
        lines.append(f"LEAK {rel}:{finding.line} sha256:{finding.hash_prefix}")
    if report.clean:
        lines.append(
            f"clean: {report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
    else:
        lines.append(
            f"blocked: {len(report.findings)} finding(s) across "
            f"{report.files_scanned} files, {report.hashes_compared} hashes compared"
        )
    return "\n".join(lines)


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument("--root", default=os.getcwd(), help="repository root")
    parser.add_argument("--blocklist", default=DEFAULT_BLOCKLIST, help="blocklist JSON path")
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        help="surface directory to scan (repeatable); defaults to all known surfaces",
    )
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked_hashes(args.blocklist)
    except BlocklistError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2

    surfaces = tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    report = scan(args.root, blocked, surfaces)
    print(format_report(report, args.root))
    return 0 if report.clean else 1


if __name__ == "__main__":
    sys.exit(main())
