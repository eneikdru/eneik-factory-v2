#!/usr/bin/env python3
"""Entity leak guard: scans text for blocked hash tokens.

Exit codes:
  0 - no blocked hash found
  1 - at least one blocked hash found (hard blocking gate)
  2 - usage / input error
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Iterable, List


def load_blocked_hashes(path: Path) -> List[str]:
    if not path.exists():
        return []
    raw = path.read_text(encoding="utf-8").strip()
    if not raw:
        return []
    try:
        data = json.loads(raw)
    except json.JSONDecodeError:
        return [line.strip() for line in raw.splitlines() if line.strip()]
    if isinstance(data, dict):
        values = data.get("blocked_hashes", [])
    else:
        values = data
    return [str(v).strip() for v in values if str(v).strip()]


def scan(text: str, blocked: Iterable[str]) -> List[str]:
    hits: List[str] = []
    for token in blocked:
        if token and token in text:
            hits.append(token)
    return hits


def main(argv: List[str]) -> int:
    parser = argparse.ArgumentParser(description="Entity leak guard")
    parser.add_argument("--blocked", required=True, help="Path to blocked hash list")
    parser.add_argument("--input", required=True, help="Path to text to scan")
    args = parser.parse_args(argv)

    blocked_path = Path(args.blocked)
    input_path = Path(args.input)
    if not input_path.exists():
        print(f"entity_leak_guard: input not found: {input_path}", file=sys.stderr)
        return 2

    blocked = load_blocked_hashes(blocked_path)
    text = input_path.read_text(encoding="utf-8", errors="replace")
    hits = scan(text, blocked)
    if hits:
        for hit in hits:
            print(f"entity_leak_guard: BLOCKED hash detected: {hit}", file=sys.stderr)
        return 1
    print("entity_leak_guard: clean")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
