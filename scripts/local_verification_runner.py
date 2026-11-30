#!/usr/bin/env python3
"""Local verification runner: executes the entity leak guard gate locally.

Exit codes:
  0 - gate passed
  1 - gate failed (leak detected)
  2 - configuration error
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

_SCRIPTS_DIR = Path(__file__).resolve().parent
if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

import entity_leak_guard  # noqa: E402


def run(root: Path, blocked_hashes_path: Path, report_path: Path | None = None) -> int:
    if not blocked_hashes_path.exists():
        print(
            f"local_verification_runner: blocked hashes file not found: {blocked_hashes_path}",
            file=sys.stderr,
        )
        return 2

    result = entity_leak_guard.scan_tree(root=root, blocked_hashes_path=blocked_hashes_path)

    if report_path is not None:
        entity_leak_guard.write_report(result, report_path)

    if result.matches:
        print(
            f"local_verification_runner: FAIL - {len(result.matches)} leak(s) "
            f"across {result.scanned} entities scanned",
            file=sys.stderr,
        )
        for m in result.matches:
            print(f"  hash={m.hash} path={m.path}", file=sys.stderr)
        return 1

    print(f"local_verification_runner: PASS - {result.scanned} entities scanned, 0 matches")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run local verification gates.")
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
    report_path = Path(args.report).resolve() if args.report else None
    return run(root=root, blocked_hashes_path=blocked_path, report_path=report_path)


if __name__ == "__main__":
    raise SystemExit(main())
