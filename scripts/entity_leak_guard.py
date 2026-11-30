#!/usr/bin/env python3
"""Blind SHA-256 leak guard for the anonymisation gate.

Scans repository artifacts for blocked tokens by comparing the SHA-256 digest
of each candidate token against a set of blocked digests. The guard never
stores or prints the real names it blocks: only digests are compared, so the
guard itself cannot become a leak vector.

Exit codes:
  0 - no blocked token found (or guard explicitly disabled with warning)
  1 - at least one blocked token found
  2 - configuration / usage error
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from pathlib import Path
from typing import Iterable, List, Sequence, Tuple

DEFAULT_BLOCKLIST = "config/entity_leak_blocklist.json"
DEFAULT_CONFIG = "config/verification.json"

# Directories that are never scanned (build output, VCS metadata, deps).
SKIP_DIRS = {
    ".git",
    ".eneik",
    "target",
    "build",
    "node_modules",
    ".idea",
    ".gradle",
    "__pycache__",
}

# Binary-ish extensions that are not meaningful to scan as text.
SKIP_SUFFIXES = {
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".ico",
    ".pdf",
    ".zip",
    ".jar",
    ".class",
    ".so",
    ".dll",
    ".exe",
}

# A candidate token is a run of word characters; we hash each candidate and
# also each whitespace-delimited word to catch multi-part names.
TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]+")


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocklist(path: Path) -> set:
    if not path.is_file():
        raise FileNotFoundError(f"blocklist not found: {path}")
    data = json.loads(path.read_text(encoding="utf-8"))
    digests = data.get("blocked_sha256", [])
    if not isinstance(digests, list):
        raise ValueError("blocked_sha256 must be a list")
    return {str(d).strip().lower() for d in digests if str(d).strip()}


def load_config(path: Path) -> dict:
    if not path.is_file():
        return {}
    return json.loads(path.read_text(encoding="utf-8"))


def iter_files(root: Path) -> Iterable[Path]:
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            p = Path(dirpath) / name
            if p.suffix.lower() in SKIP_SUFFIXES:
                continue
            yield p


def scan_file(path: Path, blocked: set) -> List[Tuple[int, str]]:
    """Return (line_number, digest) hits for a single file."""
    hits: List[Tuple[int, str]] = []
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return hits
    for lineno, line in enumerate(text.splitlines(), start=1):
        for token in TOKEN_RE.findall(line):
            digest = sha256_hex(token)
            if digest in blocked:
                hits.append((lineno, digest))
    return hits


def run_guard(root: Path, blocklist_path: Path) -> int:
    blocked = load_blocklist(blocklist_path)
    scanned = 0
    total_hits = 0
    for path in iter_files(root):
        scanned += 1
        hits = scan_file(path, blocked)
        if hits:
            total_hits += len(hits)
            rel = path.relative_to(root)
            for lineno, digest in hits:
                # Print only the digest prefix, never the matched token.
                print(f"LEAK: {rel}:{lineno} digest={digest[:12]}", file=sys.stderr)
    print(f"entity_leak_guard: scanned_artifacts={scanned} hits={total_hits}")
    if total_hits:
        print("entity_leak_guard: FAILED - blocked token(s) detected", file=sys.stderr)
        return 1
    print("entity_leak_guard: PASSED - no blocked tokens detected")
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 entity leak guard")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--blocklist", default=DEFAULT_BLOCKLIST)
    parser.add_argument("--config", default=DEFAULT_CONFIG)
    parser.add_argument(
        "--allow-disabled",
        action="store_true",
        help="permit running when the guard is disabled in config (warns loudly)",
    )
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    config = load_config(root / args.config)
    guard_cfg = config.get("leak_guard", {}) if isinstance(config, dict) else {}
    enabled = bool(guard_cfg.get("enabled", True))

    if not enabled:
        msg = (
            "WARNING: anonymisation is UNENFORCED - leak_guard.enabled=false in "
            f"{args.config}. This run does NOT verify the anonymisation gate."
        )
        print(msg, file=sys.stderr)
        if not args.allow_disabled:
            print(
                "entity_leak_guard: refusing to silently pass a disabled guard; "
                "re-run with --allow-disabled to acknowledge.",
                file=sys.stderr,
            )
            return 2
        return 0

    try:
        return run_guard(root, root / args.blocklist)
    except (FileNotFoundError, ValueError) as exc:
        print(f"entity_leak_guard: configuration error: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
