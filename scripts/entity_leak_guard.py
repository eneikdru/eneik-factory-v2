#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds or prints a plaintext blocked name: blocked names are
stored only as SHA-256 hex digests, and matches are reported as
``<path>:<line>:<hash-prefix>``.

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
from typing import Iterable, Iterator, Sequence

HASH_PREFIX_LEN = 12
DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")

# Surfaces covered by the single implementation: source code, prompts,
# logs and context bundles. Extensions are matched case-insensitively.
SCAN_EXTENSIONS = frozenset(
    {
        # code
        ".py", ".java", ".js", ".mjs", ".cjs", ".ts", ".svelte", ".go",
        ".rs", ".rb", ".sh", ".sql", ".kt", ".kts", ".cs", ".php",
        # prompts / docs / context bundles
        ".md", ".txt", ".prompt", ".json", ".jsonl", ".yaml", ".yml",
        ".toml", ".xml", ".properties", ".csv",
        # logs
        ".log", ".out", ".err",
    }
)

# Directories never scanned: VCS metadata, dependency trees, build output.
SKIP_DIRS = frozenset(
    {
        ".git", ".hg", ".svn", "node_modules", "target", "build", "dist",
        "__pycache__", ".venv", "venv", ".mypy_cache", ".pytest_cache",
    }
)

# A token is a maximal run of characters that can appear inside a name.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class Match:
    """A single blocked-hash hit. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str

    def render(self) -> str:
        return f"{self.path}:{self.line}:{self.hash_prefix}"


@dataclass(frozen=True)
class ScanReport:
    files_scanned: int
    hashes_compared: int
    matches: Sequence[Match]

    def render(self) -> str:
        lines = [m.render() for m in self.matches]
        lines.append(
            f"entity_leak_guard: scanned {self.files_scanned} files, "
            f"compared {self.hashes_compared} hashes, "
            f"found {len(self.matches)} match(es)"
        )
        return "\n".join(lines)


class GuardConfigError(RuntimeError):
    """Raised when the blocked-hash registry is missing or malformed."""


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: Path) -> frozenset[str]:
    """Load blocked SHA-256 digests. Accepts a JSON list or {"hashes": [...]}."""
    if not path.is_file():
        raise GuardConfigError(f"blocked hash registry not found: {path}")
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise GuardConfigError(f"cannot read blocked hash registry {path}: {exc}") from exc

    if isinstance(raw, dict):
        raw = raw.get("hashes", [])
    if not isinstance(raw, list):
        raise GuardConfigError(
            f"blocked hash registry {path} must be a list or contain a 'hashes' list"
        )

    digests: set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError(f"blocked hash entry is not a string in {path}")
        digest = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise GuardConfigError(
                f"blocked hash entry in {path} is not a SHA-256 hex digest"
            )
        digests.add(digest)
    return frozenset(digests)


def iter_candidate_files(root: Path) -> Iterator[Path]:
    """Yield every scannable file under root, skipping VCS/dependency dirs."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for name in sorted(filenames):
            candidate = Path(dirpath) / name
            if candidate.suffix.lower() in SCAN_EXTENSIONS:
                yield candidate


def iter_tokens(line: str) -> Iterable[str]:
    """Yield candidate tokens from a line, plus the whole trimmed line."""
    stripped = line.strip()
    if stripped:
        yield stripped
    for token in TOKEN_RE.findall(line):
        yield token


def scan_file(path: Path, blocked: frozenset[str], root: Path) -> list[Match]:
    """Scan one file. Returns matches carrying only path, line and hash prefix."""
    matches: list[Match] = []
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return matches

    rel = path.relative_to(root).as_posix()
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in iter_tokens(line):
            digest = sha256_hex(token)
            if digest in blocked:
                matches.append(
                    Match(path=rel, line=lineno, hash_prefix=digest[:HASH_PREFIX_LEN])
                )
                break
    return matches


def scan(root: Path, blocked: frozenset[str]) -> ScanReport:
    """Scan every candidate file under root against the blocked digests."""
    files_scanned = 0
    matches: list[Match] = []
    for candidate in iter_candidate_files(root):
        files_scanned += 1
        matches.extend(scan_file(candidate, blocked, root))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked),
        matches=matches,
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard: reports hashes and file references only."
    )
    parser.add_argument(
        "--root",
        default=".",
        help="directory to scan (default: current directory)",
    )
    parser.add_argument(
        "--blocked-hashes",
        default=str(DEFAULT_BLOCKED_HASHES),
        help=f"blocked SHA-256 registry (default: {DEFAULT_BLOCKED_HASHES})",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    root = Path(args.root).resolve()
    if not root.is_dir():
        print(f"entity_leak_guard: scan root is not a directory: {root}", file=sys.stderr)
        return 2

    try:
        blocked = load_blocked_hashes(Path(args.blocked_hashes))
    except GuardConfigError as exc:
        print(f"entity_leak_guard: {exc}", file=sys.stderr)
        return 2

    report = scan(root, blocked)
    print(report.render())
    return 1 if report.matches else 0


if __name__ == "__main__":
    sys.exit(main())
