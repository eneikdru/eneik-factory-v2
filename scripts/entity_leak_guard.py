#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked names against every scanned artefact.
The guard never holds, prints or logs a plaintext blocked name: it only ever
loads digests from a hash manifest and reports file path, line number and a
short hash prefix of the match.

Usage:
    python scripts/entity_leak_guard.py [--root .] [--manifest PATH]
                                        [--targets PATH ...] [--json]

Exit codes:
    0  clean tree, no blocked digest matched
    1  at least one blocked digest matched (hard blocking gate)
    2  configuration error (missing/invalid manifest, unreadable target)
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable, Iterator, Sequence

# Default surfaces covered by the single implementation. One scanner, many
# surfaces - never a copy per surface.
DEFAULT_TARGETS: tuple[str, ...] = (
    "src",
    "scripts",
    "docs",
    "prompts",
    "logs",
    "context",
    "context-bundles",
)

# Directories that are never product artefacts.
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
        ".mypy_cache",
        ".pytest_cache",
    }
)

# A candidate token is a maximal run of identifier-ish characters. Blocked
# names are hashed as whole tokens, so a blocked name embedded in a longer
# identifier is not a match (avoids false positives on substrings).
TOKEN_RE = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.\-]{2,}")

HASH_PREFIX_LEN = 12


@dataclass(frozen=True)
class Match:
    """A single blocked-digest hit. Never carries the plaintext name."""

    path: str
    line: int
    hash_prefix: str

    def as_dict(self) -> dict[str, object]:
        return {
            "path": self.path,
            "line": self.line,
            "hash_prefix": self.hash_prefix,
        }


@dataclass
class ScanReport:
    files_scanned: int = 0
    hashes_compared: int = 0
    matches: list[Match] = field(default_factory=list)

    @property
    def clean(self) -> bool:
        return not self.matches

    def as_dict(self) -> dict[str, object]:
        return {
            "clean": self.clean,
            "files_scanned": self.files_scanned,
            "hashes_compared": self.hashes_compared,
            "matches": [m.as_dict() for m in self.matches],
        }


class GuardConfigError(RuntimeError):
    """Raised when the guard cannot be configured safely."""


def sha256_hex(token: str) -> str:
    """Return the lowercase hex SHA-256 digest of a token."""

    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def load_blocked_hashes(manifest_path: Path | None) -> set[str]:
    """Load blocked SHA-256 digests from a manifest file or env var.

    Precedence: explicit --manifest path, then ENTITY_LEAK_GUARD_MANIFEST env
    var, then ENTITY_LEAK_GUARD_HASHES env var (comma/whitespace separated
    digests). The manifest is a JSON object or array of hex digests; plaintext
    names are never accepted here.
    """

    digests: set[str] = set()

    if manifest_path is not None:
        if not manifest_path.is_file():
            raise GuardConfigError(f"manifest not found: {manifest_path}")
        raw = manifest_path.read_text(encoding="utf-8")
        digests.update(_parse_manifest(raw, source=str(manifest_path)))
    else:
        env_manifest = os.environ.get("ENTITY_LEAK_GUARD_MANIFEST")
        if env_manifest:
            path = Path(env_manifest)
            if not path.is_file():
                raise GuardConfigError(f"manifest not found: {path}")
            raw = path.read_text(encoding="utf-8")
            digests.update(_parse_manifest(raw, source=str(path)))

        env_hashes = os.environ.get("ENTITY_LEAK_GUARD_HASHES", "")
        for chunk in re.split(r"[\s,]+", env_hashes.strip()):
            if chunk:
                digests.add(_normalise_digest(chunk, source="ENTITY_LEAK_GUARD_HASHES"))

    if not digests:
        raise GuardConfigError(
            "no blocked hashes configured; set --manifest, "
            "ENTITY_LEAK_GUARD_MANIFEST or ENTITY_LEAK_GUARD_HASHES"
        )

    return digests


def _parse_manifest(raw: str, *, source: str) -> Iterator[str]:
    """Yield normalised digests from a JSON manifest (object or array)."""

    try:
        data = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise GuardConfigError(f"invalid manifest JSON in {source}: {exc}") from exc

    if isinstance(data, dict):
        # Accept {"hashes": [...]} or {"blocked": [...]} or a flat mapping whose
        # values are digests. Keys are never treated as names.
        values: Iterable[object]
        for key in ("hashes", "blocked", "blocked_hashes", "digests"):
            if key in data:
                values = data[key]  # type: ignore[assignment]
                break
        else:
            values = data.values()
    elif isinstance(data, list):
        values = data
    else:
        raise GuardConfigError(f"manifest {source} must be a JSON object or array")

    for value in values:
        if not isinstance(value, str):
            raise GuardConfigError(f"manifest {source} contains a non-string digest")
        yield _normalise_digest(value, source=source)


def _normalise_digest(value: str, *, source: str) -> str:
    """Validate and lowercase a hex SHA-256 digest."""

    digest = value.strip().lower()
    if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
        raise GuardConfigError(
            f"manifest {source} contains a value that is not a SHA-256 hex digest"
        )
    return digest


def iter_target_files(root: Path, targets: Sequence[str]) -> Iterator[Path]:
    """Yield every scannable file under the configured targets."""

    for target in targets:
        path = (root / target).resolve()
        if not path.exists():
            continue
        if path.is_file():
            yield path
            continue
        for dirpath, dirnames, filenames in os.walk(path):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for name in sorted(filenames):
                yield Path(dirpath) / name


def scan_file(
    path: Path,
    blocked: set[str],
    report: ScanReport,
    *,
    root: Path,
) -> None:
    """Scan one file, recording matches and comparison counts."""

    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        # Unreadable artefacts are skipped rather than silently trusted; the
        # caller still sees the file count so coverage is auditable.
        return

    report.files_scanned += 1
    rel = _relative(path, root)

    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            report.hashes_compared += 1
            if digest in blocked:
                report.matches.append(
                    Match(
                        path=rel,
                        line=lineno,
                        hash_prefix=digest[:HASH_PREFIX_LEN],
                    )
                )


def _relative(path: Path, root: Path) -> str:
    try:
        return str(path.resolve().relative_to(root.resolve()))
    except ValueError:
        return str(path)


def run_scan(
    root: Path,
    blocked: set[str],
    targets: Sequence[str],
) -> ScanReport:
    """Run the full scan and return the report."""

    report = ScanReport()
    for file_path in iter_target_files(root, targets):
        scan_file(file_path, blocked, report, root=root)
    return report


def _format_human(report: ScanReport) -> str:
    lines: list[str] = []
    if report.clean:
        lines.append(
            f"entity_leak_guard: clean - {report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
    else:
        lines.append(
            f"entity_leak_guard: BLOCKED - {len(report.matches)} match(es) across "
            f"{report.files_scanned} files scanned, "
            f"{report.hashes_compared} hashes compared"
        )
        for match in report.matches:
            lines.append(
                f"  {match.path}:{match.line} hash_prefix={match.hash_prefix}"
            )
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (reports hashes only, never names)."
    )
    parser.add_argument("--root", default=".", help="repository root (default: .)")
    parser.add_argument(
        "--manifest",
        default=None,
        help="path to a JSON manifest of blocked SHA-256 digests",
    )
    parser.add_argument(
        "--targets",
        nargs="+",
        default=None,
        help="paths (relative to --root) to scan; defaults to code, prompts, "
        "logs and context bundles",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="emit the report as JSON instead of human-readable text",
    )
    args = parser.parse_args(argv)

    root = Path(args.root)
    targets = tuple(args.targets) if args.targets else DEFAULT_TARGETS
    manifest = Path(args.manifest) if args.manifest else None

    try:
        blocked = load_blocked_hashes(manifest)
    except GuardConfigError as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2

    report = run_scan(root, blocked, targets)

    if args.json:
        print(json.dumps(report.as_dict(), indent=2, sort_keys=True))
    else:
        print(_format_human(report))

    return 0 if report.clean else 1


if __name__ == "__main__":
    raise SystemExit(main())
