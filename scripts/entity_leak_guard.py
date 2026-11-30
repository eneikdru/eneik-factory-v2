#!/usr/bin/env python3
"""Blind SHA-256 anonymisation leak guard.

Scans repository artifacts for blocked tokens by comparing SHA-256 digests of
candidate tokens against a digest set. The guard never stores or prints the
plaintext blocked tokens, so it cannot itself become a leak vector.

Exit codes:
  0 - no blocked token found (or guard disabled via --allow-disabled)
  1 - at least one blocked token found
  2 - configuration error (missing digest file, unreadable root)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from pathlib import Path

DEFAULT_DIGEST_FILE = "config/entity_leak_guard.sha256"
SKIP_DIRS = {".git", "node_modules", "target", "build", ".eneik"}
TEXT_SUFFIXES = {
    ".java", ".kt", ".py", ".js", ".ts", ".svelte", ".json", ".yml", ".yaml",
    ".xml", ".properties", ".md", ".txt", ".sql", ".sh", ".toml", ".cfg", ".ini",
}


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def load_blocked_digests(digest_file: Path) -> set[str]:
    if not digest_file.is_file():
        raise FileNotFoundError(f"digest file not found: {digest_file}")
    digests: set[str] = set()
    for raw in digest_file.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        digests.add(line.lower())
    return digests


def iter_candidate_files(root: Path):
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            path = Path(dirpath) / name
            if path.suffix.lower() in TEXT_SUFFIXES:
                yield path


def scan(root: Path, blocked: set[str]) -> tuple[int, list[str]]:
    scanned = 0
    hits: list[str] = []
    for path in iter_candidate_files(root):
        try:
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        scanned += 1
        for token in text.split():
            cleaned = token.strip(".,;:()[]{}\"'`<>")
            if not cleaned:
                continue
            if sha256_hex(cleaned) in blocked:
                rel = path.relative_to(root)
                hits.append(str(rel))
                break
    return scanned, hits


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind SHA-256 anonymisation leak guard")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--digests", default=DEFAULT_DIGEST_FILE, help="blocked digest file")
    parser.add_argument("--log", default=None, help="write run log to this path")
    parser.add_argument(
        "--allow-disabled",
        action="store_true",
        help="warn and exit 0 instead of failing when the digest file is absent",
    )
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    digest_file = (root / args.digests).resolve()

    log_lines: list[str] = []

    try:
        blocked = load_blocked_digests(digest_file)
    except FileNotFoundError as exc:
        if args.allow_disabled:
            msg = f"WARNING: anonymisation leak guard is UNENFORCED - {exc}"
            print(msg, file=sys.stderr)
            log_lines.append(msg)
            _write_log(args.log, log_lines)
            return 0
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    scanned, hits = scan(root, blocked)
    log_lines.append(f"leak_guard: scanned_artifacts={scanned} blocked_digests={len(blocked)}")

    if hits:
        log_lines.append(f"leak_guard: FAILED hits={len(hits)}")
        for rel in hits:
            log_lines.append(f"leak_guard: hit_in={rel}")
        _write_log(args.log, log_lines)
        print(f"Leak guard FAILED: {len(hits)} artifact(s) contain a blocked token.", file=sys.stderr)
        return 1

    log_lines.append("leak_guard: PASSED")
    _write_log(args.log, log_lines)
    print(f"Leak guard passed: scanned {scanned} artifact(s).")
    return 0


def _write_log(log_path: str | None, lines: list[str]) -> None:
    if not log_path:
        return
    target = Path(log_path)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n".join(lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    sys.exit(main())
