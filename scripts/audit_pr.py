#!/usr/bin/env python3
"""PR audit entrypoint: runs the entity leak guard as a hard blocking gate.

Exit codes:
  0 - clean
  1 - leak detected (blocking)
  2 - usage / configuration error
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

# Import the guard by path so this script works from any cwd.
_SCRIPTS_DIR = Path(__file__).resolve().parent
if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

import entity_leak_guard  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Audit a tree for blocked entity leaks.")
    parser.add_argument("--root", default=".", help="Repository root to scan")
    parser.add_argument(
        "--blocked-hashes",
        default=None,
        help="Path to blocked_hashes.json (default: <root>/docs/factory-2.0/blocked_hashes.json)",
    )
    parser.add_argument(
        "--report",
        default=None,
        help="Optional path to write the JSON audit report",
    )
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    blocked_path = (
        Path(args.blocked_hashes).resolve()
        if args.blocked_hashes
        else root / "docs" / "factory-2.0" / "blocked_hashes.json"
    )

    if not blocked_path.exists():
        print(f"audit_pr: blocked hashes file not found: {blocked_path}", file=sys.stderr)
        return 2

    result = entity_leak_guard.scan_tree(root=root, blocked_hashes_path=blocked_path)

    if args.report:
        entity_leak_guard.write_report(result, Path(args.report))

    if result.matches:
        print(
            f"audit_pr: BLOCKED - {len(result.matches)} leak(s) detected "
            f"across {result.scanned} entities scanned",
            file=sys.stderr,
        )
        for m in result.matches:
            print(f"  hash={m.hash} path={m.path}", file=sys.stderr)
        return 1

    print(f"audit_pr: OK - {result.scanned} entities scanned, 0 matches")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
