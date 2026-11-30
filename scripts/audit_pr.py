#!/usr/bin/env python3
"""PR audit entry point.

Runs the blind SHA-256 leak guard as a hard blocking gate. Any blocked digest
found in the scanned tree fails the audit with a non-zero exit code.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Iterable, List

from entity_leak_guard import load_blocked_hashes, scan


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Run the PR audit gates.")
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        type=Path,
        help="Path to the blocked-name digest file.",
    )
    parser.add_argument(
        "--root",
        action="append",
        dest="roots",
        type=Path,
        default=None,
        help="Root path to scan (repeatable). Defaults to the current directory.",
    )
    return parser


def run(argv: Iterable[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(list(argv) if argv is not None else None)
    try:
        blocked = load_blocked_hashes(args.blocked_hashes)
    except (OSError, ValueError) as exc:
        print(f"audit_pr: configuration error: {exc}", file=sys.stderr)
        return 2
    roots: List[Path] = args.roots or [Path(".")]
    report = scan(roots, blocked)
    print("leak_guard:")
    print(report.render())
    if not report.clean:
        print("audit_pr: FAILED - blocked digest detected", file=sys.stderr)
        return 1
    print("audit_pr: OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(run())
