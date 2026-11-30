#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard itself ever holding or printing a real
blocked name.

Design invariants (BARCAN-TAG-07):
  * The guard never stores, prints or logs a plaintext blocked name. The
    registry file holds only SHA-256 hex digests.
  * Report output is limited to: file path, line number, hash prefix.
  * One implementation covers every surface (code, prompts, logs, context
    bundles) via a single recursive walk with a shared extension filter.
  * Exit code is the gate: 0 = clean, 1 = leak found, 2 = usage/config error.

Usage:
    ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
        python3 scripts/entity_leak_guard.py [--root PATH] [--registry PATH]
                                             [--salt SALT] [--json] [--quiet]

The salt is a secret supplied via the ENTITY_LEAK_GUARD_SALT environment
variable or --salt. It is never committed. Without a salt the guard fails
loudly with exit code 2 rather than silently passing.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from dataclasses import dataclass, field
from typing import Iterable, Iterator, List, Optional, Sequence, Set, Tuple

# ---------------------------------------------------------------------------
# Constants
# ---------------------------------------------------------------------------

DEFAULT_REGISTRY = os.path.join(
    os.path.dirname(os.path.abspath(__file__)),
    "..",
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces the guard must cover with the same implementation.
SCANNED_EXTENSIONS: Set[str] = {
    ".py", ".pyi",
    ".java", ".kt", ".kts",
    ".js", ".jsx", ".mjs", ".cjs", ".ts", ".tsx", ".svelte",
    ".go", ".rs", ".rb", ".php", ".cs", ".swift",
    ".sh", ".bash", ".zsh", ".ps1",
    ".sql", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".conf",
    ".json", ".jsonl", ".ndjson",
    ".md", ".mdx", ".rst", ".txt",
    ".xml", ".html", ".htm", ".css", ".scss",
    ".properties", ".env", ".log", ".prompt", ".tmpl", ".j2",
}

# Files without an extension that are still text surfaces worth scanning.
SCANNED_BASENAMES: Set[str] = {
    "Dockerfile", "Makefile", "Procfile", "Jenkinsfile",
    ".env", ".env.example", ".gitignore", ".dockerignore",
}

# Directories never worth walking: VCS internals, dependency caches, build
# output and the orchestrator's own bookkeeping directory.
SKIPPED_DIRS: Set[str] = {
    ".git", ".hg", ".svn",
    "node_modules", "__pycache__", ".mypy_cache", ".pytest_cache",
    ".ruff_cache", ".tox", ".venv", "venv", "env",
    "target", "build", "dist", "out", ".gradle", ".idea", ".vscode",
    ".eneik",
}

# Binary-ish extensions we refuse to read as text.
BINARY_EXTENSIONS: Set[str] = {
    ".png", ".jpg", ".jpeg", ".gif", ".bmp", ".ico", ".webp",
    ".pdf", ".zip", ".gz", ".tar", ".bz2", ".xz", ".7z",
    ".jar", ".war", ".class", ".so", ".dylib", ".dll", ".exe",
    ".woff", ".woff2", ".ttf", ".otf", ".eot",
    ".mp3", ".mp4", ".mov", ".avi", ".wav",
    ".pyc", ".pyo",
}

MAX_FILE_BYTES = 8 * 1024 * 1024  # 8 MiB per file; larger files are skipped.
HASH_PREFIX_LEN = 12

# Environment variable carrying the shared salt. The salt is a secret and is
# never committed; it is required so that stored digests cannot be reversed by
# precomputation against a dictionary of candidate names.
SALT_ENV_VAR = "ENTITY_LEAK_GUARD_SALT"

# A token is a maximal run of characters that could plausibly form a name.
# We hash every candidate token and every adjacent token pair so that names
# containing separators (spaces, dots, dashes) are still matched without the
# guard ever knowing what the name looks like.
TOKEN_RE = re.compile(r"[A-Za-z0-9_@$%+\-]{2,}")


# ---------------------------------------------------------------------------
# Data model
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class Match:
    """A single leak hit. Deliberately carries no plaintext."""

    path: str
    line: int
    hash_prefix: str

    def as_dict(self) -> dict:
        return {
            "path": self.path,
            "line": self.line,
            "hash_prefix": self.hash_prefix,
        }


@dataclass
class ScanReport:
    """Aggregate result of a scan. Contains counts and matches only."""

    files_scanned: int = 0
    hashes_compared: int = 0
    registry_size: int = 0
    matches: List[Match] = field(default_factory=list)

    @property
    def leaked(self) -> bool:
        return bool(self.matches)

    def as_dict(self) -> dict:
        return {
            "files_scanned": self.files_scanned,
            "hashes_compared": self.hashes_compared,
            "registry_size": self.registry_size,
            "leaked": self.leaked,
            "matches": [m.as_dict() for m in self.matches],
        }


class RegistryError(RuntimeError):
    """Raised when the blocked-hash registry is missing or malformed."""


class SaltError(RuntimeError):
    """Raised when the required salt is missing or empty."""


class TargetError(RuntimeError):
    """Raised when the scan target does not exist or is not a directory."""


# ---------------------------------------------------------------------------
# Hashing helpers
# ---------------------------------------------------------------------------


def sha256_hex(value: str, salt: str) -> str:
    """Return the lowercase hex SHA-256 digest of ``salt`` + ``value``.

    The salt is prepended to the candidate before hashing so that the stored
    digests are salted. The guard never stores or prints the salt.
    """

    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


def resolve_salt(cli_salt: Optional[str]) -> str:
    """Return the salt from --salt or the environment, or raise SaltError."""

    salt = cli_salt if cli_salt is not None else os.environ.get(SALT_ENV_VAR)
    if salt is None or salt == "":
        raise SaltError(
            "missing salt: set %s or pass --salt; refusing to run without a "
            "salt so digests cannot be reversed by precomputation"
            % SALT_ENV_VAR
        )
    return salt


def normalise_hash(value: str) -> str:
    """Normalise a registry entry to a lowercase hex digest."""

    return value.strip().lower()


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def load_blocked_hashes(registry_path: str) -> Set[str]:
    """Load the set of blocked SHA-256 digests.

    The registry is a JSON document of the form::

        {"blocked_hashes": ["<64 hex chars>", ...]}

    or a bare JSON list of digests. Only digests are accepted; any entry that
    is not a 64-character hex string is rejected so a plaintext name can never
    be smuggled into the registry.
    """

    if not os.path.isfile(registry_path):
        raise RegistryError(
            "blocked-hash registry not found: %s" % registry_path
        )

    try:
        with open(registry_path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except (OSError, ValueError) as exc:
        raise RegistryError(
            "blocked-hash registry is unreadable: %s" % exc
        ) from exc

    if isinstance(payload, dict):
        raw_entries = payload.get("blocked_hashes", [])
    elif isinstance(payload, list):
        raw_entries = payload
    else:
        raise RegistryError(
            "blocked-hash registry must be a list or an object with "
            "'blocked_hashes'"
        )

    if not isinstance(raw_entries, list):
        raise RegistryError("'blocked_hashes' must be a list")

    digests: Set[str] = set()
    for entry in raw_entries:
        if not isinstance(entry, str):
            raise RegistryError("blocked-hash entries must be strings")
        digest = normalise_hash(entry)
        if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
            raise RegistryError(
                "blocked-hash entry is not a SHA-256 hex digest; refusing to "
                "load a registry that may contain plaintext"
            )
        digests.add(digest)

    return digests


# ---------------------------------------------------------------------------
# File discovery
# ---------------------------------------------------------------------------


def is_scannable(path: str) -> bool:
    """Return True when a file belongs to one of the scanned surfaces."""

    basename = os.path.basename(path)
    _, ext = os.path.splitext(basename)
    ext = ext.lower()

    if ext in BINARY_EXTENSIONS:
        return False
    if basename in SCANNED_BASENAMES:
        return True
    return ext in SCANNED_EXTENSIONS


def iter_scannable_files(root: str) -> Iterator[str]:
    """Yield every scannable file under ``root`` in a deterministic order."""

    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(
            d for d in dirnames if d not in SKIPPED_DIRS and not d.startswith(".")
        )
        for filename in sorted(filenames):
            full_path = os.path.join(dirpath, filename)
            if os.path.islink(full_path):
                continue
            if is_scannable(full_path):
                yield full_path


# ---------------------------------------------------------------------------
# Candidate extraction
# ---------------------------------------------------------------------------


def iter_candidate_tokens(line: str) -> Iterator[str]:
    """Yield hashable candidate strings found on a single line.

    Both single tokens and adjacent token pairs are yielded so that blocked
    names containing separators are still matched. The guard never inspects
    what the tokens mean; it only hashes them.
    """

    tokens = TOKEN_RE.findall(line)
    for token in tokens:
        yield token
    for index in range(len(tokens) - 1):
        yield tokens[index] + " " + tokens[index + 1]


def scan_line(
    line: str,
    blocked: Set[str],
    path: str,
    line_number: int,
    report: ScanReport,
    salt: str,
) -> None:
    """Hash every candidate on ``line`` and record any registry hit."""

    for candidate in iter_candidate_tokens(line):
        digest = sha256_hex(candidate, salt)
        report.hashes_compared += 1
        if digest in blocked:
            report.matches.append(
                Match(
                    path=path,
                    line=line_number,
                    hash_prefix=digest[:HASH_PREFIX_LEN],
                )
            )


def scan_file(
    path: str, blocked: Set[str], report: ScanReport, salt: str
) -> None:
    """Scan a single file, recording matches into ``report``."""

    try:
        size = os.path.getsize(path)
    except OSError:
        return
    if size > MAX_FILE_BYTES:
        return

    try:
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            report.files_scanned += 1
            for line_number, line in enumerate(handle, start=1):
                scan_line(line, blocked, path, line_number, report, salt)
    except OSError:
        return


# ---------------------------------------------------------------------------
# Public entry point
# ---------------------------------------------------------------------------


def scan(
    root: str,
    blocked: Set[str],
    salt: str,
    files: Optional[Iterable[str]] = None,
) -> ScanReport:
    """Scan ``root`` (or an explicit ``files`` list) against ``blocked``.

    Raises TargetError when ``root`` does not exist or is not a directory, so
    a mistyped target fails loudly instead of silently passing.
    """

    if files is None:
        if not os.path.exists(root):
            raise TargetError("scan target does not exist: %s" % root)
        if not os.path.isdir(root):
            raise TargetError("scan target is not a directory: %s" % root)

    report = ScanReport(registry_size=len(blocked))
    targets: Iterable[str] = files if files is not None else iter_scannable_files(root)
    for path in targets:
        scan_file(path, blocked, report, salt)
    return report


def format_report(report: ScanReport) -> str:
    """Render a human-readable report containing no plaintext names."""

    lines: List[str] = []
    for match in report.matches:
        lines.append(
            "LEAK %s:%d hash_prefix=%s"
            % (match.path, match.line, match.hash_prefix)
        )
    lines.append(
        "compared %d hashes across %d files against %d blocked hashes"
        % (report.hashes_compared, report.files_scanned, report.registry_size)
    )
    if report.leaked:
        lines.append("result: LEAK DETECTED (%d match(es))" % len(report.matches))
    else:
        lines.append("result: CLEAN")
    return "\n".join(lines)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (hash-only, never prints names)."
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="directory to scan recursively (default: current directory)",
    )
    parser.add_argument(
        "--registry",
        default=DEFAULT_REGISTRY,
        help="path to the blocked-hash registry JSON",
    )
    parser.add_argument(
        "--salt",
        default=None,
        help=(
            "shared salt for digesting candidates; falls back to the %s "
            "environment variable" % SALT_ENV_VAR
        ),
    )
    parser.add_argument(
        "--json",
        dest="as_json",
        action="store_true",
        help="emit the report as JSON",
    )
    parser.add_argument(
        "--quiet",
        action="store_true",
        help="suppress the report; rely on the exit code only",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)

    try:
        salt = resolve_salt(args.salt)
    except SaltError as exc:
        print("entity_leak_guard: %s" % exc, file=sys.stderr)
        return 2

    try:
        blocked = load_blocked_hashes(args.registry)
    except RegistryError as exc:
        print("entity_leak_guard: %s" % exc, file=sys.stderr)
        return 2

    try:
        report = scan(args.root, blocked, salt)
    except TargetError as exc:
        print("entity_leak_guard: %s" % exc, file=sys.stderr)
        return 2

    if not args.quiet:
        if args.as_json:
            print(json.dumps(report.as_dict(), indent=2, sort_keys=True))
        else:
            print(format_report(report))

    return 1 if report.leaked else 0


if __name__ == "__main__":
    sys.exit(main())
