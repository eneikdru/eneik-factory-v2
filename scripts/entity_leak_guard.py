#!/usr/bin/env python3
"""Entity leak guard: scans text (logs, diffs, files) for blocked hash tokens.

Exit code 0 when clean, 1 when any blocked token is found. Used as a hard
blocking gate by scripts/audit_pr.py and by local verification.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Iterable, List, Sequence

BLOCKED_TOKENS_FILE = Path(__file__).resolve().parent / "blocked_entity_tokens.json"


def load_blocked_tokens(path: Path = BLOCKED_TOKENS_FILE) -> List[str]:
    """Load blocked hash tokens. Missing file means an empty blocklist."""
    if not path.exists():
        return []
    with path.open("r", encoding="utf-8") as handle:
        data = json.load(handle)
    tokens = data.get("blocked_hashes", [])
    return [str(token).strip().lower() for token in tokens if str(token).strip()]


def hash_token(raw: str) -> str:
    """Deterministic sha256 of a raw token, lower-case hex."""
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def scan_text(text: str, blocked: Sequence[str]) -> List[str]:
    """Return the blocked tokens present in text (case-insensitive)."""
    haystack = text.lower()
    return [token for token in blocked if token in haystack]


def scan_paths(paths: Iterable[Path], blocked: Sequence[str]) -> List[str]:
    """Return blocked tokens found across the given files."""
    hits: List[str] = []
    for path in paths:
        if not path.is_file():
            continue
        try:
            text = path.read_text(encoding="utf-8", errors="replace")
        except OSError as exc:  # pragma: no cover - defensive
            print(f"entity_leak_guard: cannot read {path}: {exc}", file=sys.stderr)
            continue
        hits.extend(scan_text(text, blocked))
    return hits


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blocked entity token leak guard")
    parser.add_argument("paths", nargs="*", help="Files to scan")
    parser.add_argument("--blocked-file", default=str(BLOCKED_TOKENS_FILE))
    args = parser.parse_args(argv)

    blocked = load_blocked_tokens(Path(args.blocked_file))
    if not blocked:
        print("entity_leak_guard: no blocked tokens configured, nothing to check")
        return 0

    hits = scan_paths([Path(p) for p in args.paths], blocked)
    if hits:
        for token in sorted(set(hits)):
            print(f"entity_leak_guard: BLOCKED token detected: {token}", file=sys.stderr)
        return 1

    print(f"entity_leak_guard: clean ({len(blocked)} blocked tokens checked)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
