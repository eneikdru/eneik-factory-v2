#!/usr/bin/env python3
"""Blind SHA-256 entity leak guard.

Compares SHA-256 hashes of blocked entity names against every scanned
artefact (code, prompts, logs, context bundles). The guard never holds or
prints a plaintext blocked name: it only ever reads the hash list and emits
file path, line number and a short hash prefix.

Exit codes:
    0 - clean tree, no blocked hash matched
    1 - at least one blocked hash matched (blocking gate)
    2 - configuration / usage error (fail closed)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Iterator, List, Sequence, Set, Tuple

DEFAULT_HASH_FILE = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces covered by the single implementation: code, prompts, logs, context bundles.
DEFAULT_INCLUDE_SUFFIXES: Tuple[str, ...] = (
    ".java", ".kt", ".py", ".js", ".mjs", ".cjs", ".ts", ".svelte",
    ".json", ".yaml", ".yml", ".xml", ".properties", ".sql", ".md",
    ".txt", ".log", ".prompt", ".tmpl", ".html", ".css",
)

DEFAULT_EXCLUDE_DIRS: Tuple[str, ...] = (
    ".git", "node_modules", "target", "build", "dist", ".venv", "venv",
    "__pycache__", ".idea", ".gradle",
)

# Token boundary: a blocked name is matched as a whole token, not as a substring
# of an unrelated identifier. This keeps the guard blind (hash-only) while still
# being precise about what counts as a leak.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")

HASH_PREFIX_LEN = 12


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
    findings: Sequence[Finding]

    def render(self) -> str:
        lines: List[str] = []
        for finding in self.findings:
            lines.append(finding.render())
        lines.append(
            "entity_leak_guard: scanned {files} files, compared {hashes} hashes, "
            "{hits} match(es)".format(
                files=self.files_scanned,
                hashes=self.hashes_compared,
                hits=len(self.findings),
            )
        )
        return "\n".join(lines)


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely (fail closed)."""


def _sha256(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(path: str) -> Set[str]:
    """Load the blocked hash list. Accepts a JSON array or {"hashes": [...]}."""
    if not os.path.isfile(path):
        raise GuardConfigError(f"blocked hash file not found: {path}")
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except (OSError, ValueError) as exc:
        raise GuardConfigError(f"cannot read blocked hash file {path}: {exc}") from exc

    if isinstance(payload, dict):
        raw = payload.get("hashes", [])
    elif isinstance(payload, list):
        raw = payload
    else:
        raise GuardConfigError("blocked hash file must be a JSON array or object with 'hashes'")

    hashes: Set[str] = set()
    for entry in raw:
        if not isinstance(entry, str):
            raise GuardConfigError("blocked hash entries must be strings")
        normalized = entry.strip().lower()
        if not re.fullmatch(r"[0-9a-f]{64}", normalized):
            raise GuardConfigError("blocked hash entries must be 64-char hex SHA-256 digests")
        hashes.add(normalized)
    return hashes


def iter_files(
    roots: Iterable[str],
    include_suffixes: Sequence[str],
    exclude_dirs: Sequence[str],
) -> Iterator[str]:
    excluded = set(exclude_dirs)
    for root in roots:
        if os.path.isfile(root):
            yield root
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = sorted(d for d in dirnames if d not in excluded)
            for name in sorted(filenames):
                if include_suffixes and not name.lower().endswith(tuple(include_suffixes)):
                    continue
                yield os.path.join(dirpath, name)


def scan_file(path: str, blocked: Set[str]) -> List[Finding]:
    findings: List[Finding] = []
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for lineno, line in enumerate(handle, start=1):
                for match in TOKEN_RE.finditer(line):
                    digest = _sha256(match.group(0))
                    if digest in blocked:
                        findings.append(
                            Finding(
                                path=path,
                                line=lineno,
                                hash_prefix=digest[:HASH_PREFIX_LEN],
                            )
                        )
    except OSError:
        # Unreadable file: skip silently rather than leaking its content.
        return findings
    return findings


def scan(
    roots: Sequence[str],
    blocked: Set[str],
    include_suffixes: Sequence[str] = DEFAULT_INCLUDE_SUFFIXES,
    exclude_dirs: Sequence[str] = DEFAULT_EXCLUDE_DIRS,
) -> ScanReport:
    findings: List[Finding] = []
    files_scanned = 0
    for path in iter_files(roots, include_suffixes, exclude_dirs):
        files_scanned += 1
        findings.extend(scan_file(path, blocked))
    return ScanReport(
        files_scanned=files_scanned,
        hashes_compared=len(blocked),
        findings=findings,
    )


def _parse_args(argv: Sequence[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 entity leak guard (hash-only, never prints plaintext names).",
    )
    parser.add_argument(
        "roots",
        nargs="*",
        default=["."],
        help="Files or directories to scan (default: current directory).",
    )
    parser.add_argument(
        "--hashes",
        default=DEFAULT_HASH_FILE,
        help="Path to the blocked SHA-256 hash list (JSON).",
    )
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(sys.argv[1:] if argv is None else argv)
    try:
        blocked = load_blocked_hashes(args.hashes)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = scan(args.roots, blocked)
    print(report.render())
    return 1 if report.findings else 0


if __name__ == "__main__":
    sys.exit(main())
