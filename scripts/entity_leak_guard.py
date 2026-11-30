#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact
(source, prompts, logs, context bundles) using a single implementation.

The guard never holds or prints a plaintext blocked name: it only ever
reads pre-computed hashes from the blocked-hash file and reports the
file path, line number and a short hash prefix of any match.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found (blocking)
    2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_SCAN_ROOTS = (
    "src",
    "scripts",
    "docs",
    "frontend/src",
    "prompts",
    "logs",
    "context",
    "contexts",
)
DEFAULT_EXCLUDES = (
    ".git",
    "node_modules",
    "target",
    "build",
    "dist",
    ".eneik",
    "__pycache__",
)
HASH_PREFIX_LEN = 12
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class Finding:
    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    findings: Tuple[Finding, ...]

    @property
    def clean(self) -> bool:
        return not self.findings

    def render(self) -> str:
        lines = [
            f"files_scanned={self.files_scanned}",
            f"hashes_compared={self.hashes_compared}",
            f"findings={len(self.findings)}",
        ]
        for finding in self.findings:
            lines.append(finding.render())
        return "\n".join(lines)


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> Set[str]:
    """Load pre-computed SHA-256 hashes of blocked names.

    Accepts either a JSON list of hex strings or an object with a
    ``hashes`` list. Plaintext names are never accepted here.
    """
    if not path.is_file():
        raise FileNotFoundError(f"blocked hash file not found: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        raw = raw.get("hashes", [])
    if not isinstance(raw, list):
        raise ValueError("blocked hash file must contain a list of hashes")
    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise ValueError("blocked hash entries must be strings")
        value = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", value):
            raise ValueError("blocked hash entries must be 64-char hex SHA-256")
        hashes.add(value)
    return hashes


def _iter_files(roots: Sequence[Path], excludes: Sequence[str]) -> Iterator[Path]:
    exclude_set = set(excludes)
    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in exclude_set]
            for name in filenames:
                candidate = Path(dirpath) / name
                if any(part in exclude_set for part in candidate.parts):
                    continue
                yield candidate


def _read_text(path: Path) -> str | None:
    try:
        return path.read_text(encoding="utf-8", errors="ignore")
    except (OSError, UnicodeError):
        return None


def scan(
    roots: Sequence[Path],
    blocked_hashes: Set[str],
    excludes: Sequence[str] = DEFAULT_EXCLUDES,
) -> ScanReport:
    """Scan every file under ``roots`` for any blocked hash.

    A single implementation covers code, prompts, logs and context
    bundles: each token in each line is hashed and compared against the
    blocked set. Only the file path, line number and hash prefix of a
    match are recorded.
    """
    findings: List[Finding] = []
    files_scanned = 0
    hashes_compared = 0
    for path in _iter_files(roots, excludes):
        text = _read_text(path)
        if text is None:
            continue
        files_scanned += 1
        for lineno, line in enumerate(text.splitlines(), start=1):
            for token in TOKEN_RE.findall(line):
                digest = _sha256(token)
                hashes_compared += 1
                if digest in blocked_hashes:
                    findings.append(
                        Finding(
                            path=str(path),
                            line=lineno,
                            hash_prefix=digest[:HASH_PREFIX_LEN],
                        )
                    )
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=hashes_compared,
        findings=tuple(findings),
    )


def _parse_args(argv: Iterable[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Blind SHA-256 leak guard")
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help="path to the blocked SHA-256 hash file",
    )
    parser.add_argument(
        "--root",
        action="append",
        dest="roots",
        help="root path to scan (repeatable); defaults to standard surfaces",
    )
    parser.add_argument(
        "--exclude",
        action="append",
        dest="excludes",
        help="directory name to exclude (repeatable)",
    )
    return parser.parse_args(list(argv))


def main(argv: Iterable[str] | None = None) -> int:
    args = _parse_args(sys.argv[1:] if argv is None else argv)
    try:
        blocked = load_blocked_hashes(Path(args.blocked_hashes))
    except (OSError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2
    roots = [Path(r) for r in (args.roots or DEFAULT_SCAN_ROOTS)]
    excludes = tuple(args.excludes) if args.excludes else DEFAULT_EXCLUDES
    report = scan(roots, blocked, excludes)
    print(report.render())
    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
