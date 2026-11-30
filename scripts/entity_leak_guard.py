#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The guard never stores, logs or prints plaintext blocked names. Its only
inputs are pre-computed hashes (see scripts/blocked_hashes.txt) and its only
output is file path, line number and a short hash prefix.

Exit codes:
    0 - clean tree, no blocked hash found
    1 - at least one blocked hash found
    2 - configuration or usage error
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

DEFAULT_HASH_FILE = Path(__file__).resolve().parent / "blocked_hashes.txt"

# Surfaces the guard must cover with the same implementation: source code,
# prompts, logs and context bundles. Each entry is a directory or file glob.
DEFAULT_SURFACES: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
    "context-bundles",
)

# Directories that never contain product artefacts worth scanning.
SKIP_DIRS: frozenset[str] = frozenset(
    {
        ".git",
        ".eneik",
        "node_modules",
        "target",
        "build",
        "dist",
        ".venv",
        "venv",
        "__pycache__",
    }
)

# A token is a maximal run of characters that could form a blocked name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_@.\-]{3,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Finding:
    """A single blocked-hash match. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}: sha256:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanStats:
    files_scanned: int
    hashes_compared: int


def load_blocked_hashes(hash_file: Path) -> set[str]:
    """Load lowercase hex SHA-256 digests, one per line, ignoring comments."""
    if not hash_file.is_file():
        raise SystemExit(
            f"entity_leak_guard: hash file not found: {hash_file}"
        )
    hashes: set[str] = set()
    for raw in hash_file.read_text(encoding="utf-8").splitlines():
        line = raw.strip().lower()
        if not line or line.startswith("#"):
            continue
        if not re.fullmatch(r"[0-9a-f]{64}", line):
            raise SystemExit(
                "entity_leak_guard: hash file contains a non-SHA-256 entry "
                f"at line: {raw!r}"
            )
        hashes.add(line)
    return hashes


def iter_candidate_files(
    roots: Sequence[Path], explicit_files: Sequence[Path]
) -> Iterator[Path]:
    """Yield every file under the given roots plus explicitly named files."""
    seen: set[Path] = set()
    for root in roots:
        if not root.exists():
            continue
        if root.is_file():
            resolved = root.resolve()
            if resolved not in seen:
                seen.add(resolved)
                yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                candidate = Path(dirpath) / name
                resolved = candidate.resolve()
                if resolved in seen:
                    continue
                seen.add(resolved)
                yield candidate
    for explicit in explicit_files:
        if not explicit.is_file():
            continue
        resolved = explicit.resolve()
        if resolved in seen:
            continue
        seen.add(resolved)
        yield explicit


def scan_file(path: Path, blocked: set[str]) -> tuple[list[Finding], int]:
    """Scan one file. Returns findings and the number of hashes compared."""
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return [], 0
    findings: list[Finding] = []
    compared = 0
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = hashlib.sha256(token.encode("utf-8")).hexdigest()
            compared += 1
            if digest in blocked:
                findings.append(
                    Finding(
                        path=str(path),
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )
    return findings, compared


def run_scan(
    roots: Sequence[Path],
    explicit_files: Sequence[Path],
    blocked: set[str],
) -> tuple[list[Finding], ScanStats]:
    findings: list[Finding] = []
    files_scanned = 0
    hashes_compared = 0
    for candidate in iter_candidate_files(roots, explicit_files):
        file_findings, compared = scan_file(candidate, blocked)
        files_scanned += 1
        hashes_compared += compared
        findings.extend(file_findings)
    return findings, ScanStats(
        files_scanned=files_scanned, hashes_compared=hashes_compared
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="entity_leak_guard.py",
        description=(
            "Blind SHA-256 leak guard: compares hashes of blocked names "
            "against scanned artefacts without ever handling plaintext."
        ),
    )
    parser.add_argument(
        "--hash-file",
        type=Path,
        default=DEFAULT_HASH_FILE,
        help="file with one lowercase SHA-256 hex digest per line",
    )
    parser.add_argument(
        "--surface",
        action="append",
        dest="surfaces",
        metavar="PATH",
        help=(
            "directory or file to scan; repeatable. Defaults to the "
            "standard surfaces (code, prompts, logs, context bundles)."
        ),
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.cwd(),
        help="base directory for relative surfaces (default: cwd)",
    )
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    root: Path = args.root
    surface_names: Sequence[str] = (
        tuple(args.surfaces) if args.surfaces else DEFAULT_SURFACES
    )
    roots: list[Path] = []
    explicit_files: list[Path] = []
    for name in surface_names:
        candidate = Path(name)
        if not candidate.is_absolute():
            candidate = root / candidate
        if candidate.is_file():
            explicit_files.append(candidate)
        else:
            roots.append(candidate)

    blocked = load_blocked_hashes(args.hash_file)
    findings, stats = run_scan(roots, explicit_files, blocked)

    for finding in findings:
        print(finding.render())

    if findings:
        print(
            "entity_leak_guard: FAIL "
            f"{len(findings)} blocked hash match(es) across "
            f"{stats.files_scanned} file(s), "
            f"{stats.hashes_compared} hash(es) compared"
        )
        return 1

    print(
        "entity_leak_guard: OK "
        f"{stats.files_scanned} file(s) scanned, "
        f"{stats.hashes_compared} hash(es) compared, "
        f"{len(blocked)} blocked hash(es) loaded"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
