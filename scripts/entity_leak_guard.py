#!/usr/bin/env python3
"""Entity leak guard: scans text/log input for blocked hash tokens.

Exit code 0 when clean, non-zero when any blocked hash token is found.
The blocked token list is read from a JSON file (default:
scripts/blocked_hashes.json) so the guard itself carries no real names.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

DEFAULT_BLOCKED = Path(__file__).resolve().parent / "blocked_hashes.json"


def load_blocked(path: Path) -> list[str]:
    if not path.exists():
        return []
    with path.open("r", encoding="utf-8") as fh:
        data = json.load(fh)
    if isinstance(data, dict):
        data = data.get("blocked_hashes", [])
    return [str(item).strip().lower() for item in data if str(item).strip()]


def scan(text: str, blocked: list[str]) -> list[str]:
    lowered = text.lower()
    hits: list[str] = []
    for token in blocked:
        if re.search(re.escape(token), lowered):
            hits.append(token)
    return hits


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Entity leak guard")
    parser.add_argument("paths", nargs="*", help="Files to scan; stdin when empty")
    parser.add_argument("--blocked", default=str(DEFAULT_BLOCKED))
    args = parser.parse_args(argv)

    blocked = load_blocked(Path(args.blocked))
    if not blocked:
        print("entity_leak_guard: no blocked hashes configured", file=sys.stderr)
        return 0

    if args.paths:
        chunks = []
        for raw in args.paths:
            p = Path(raw)
            if p.is_file():
                chunks.append(p.read_text(encoding="utf-8", errors="replace"))
        text = "\n".join(chunks)
    else:
        text = sys.stdin.read()

    hits = scan(text, blocked)
    if hits:
        print(
            "entity_leak_guard: BLOCKED hash token(s) detected: " + ", ".join(hits),
            file=sys.stderr,
        )
        return 1
    print("entity_leak_guard: clean")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
