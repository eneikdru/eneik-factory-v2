#!/usr/bin/env python3
"""Local verification runner: pre-commit leak gate.

Wraps ``entity_leak_guard.py`` so an operator can run one command before
committing. The runner aborts (non-zero exit) when the guard reports a leak,
and it never prints the blocked plaintext value: only path, line and a hash
prefix are surfaced.

Exit codes (mirrors the guard, plus a runner-specific usage error):
    0  clean, safe to commit
    1  leak detected, commit aborted
    2  usage / configuration error
"""

from __future__ import annotations

import argparse
import os
import sys
from typing import Optional, Sequence

_SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

import entity_leak_guard as guard  # noqa: E402  (path set up above)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Pre-commit leak gate: abort before commit on any leak."
    )
    parser.add_argument(
        "--root",
        default=os.getcwd(),
        help="repository root to scan (default: current directory)",
    )
    parser.add_argument(
        "--registry",
        default=guard.DEFAULT_REGISTRY,
        help="path to the blocked-hash registry JSON",
    )
    return parser


def run(root: str, registry: str) -> int:
    """Run the guard and translate its result into a commit decision."""

    try:
        blocked = guard.load_blocked_hashes(registry)
    except guard.RegistryError as exc:
        print("verify_no_leak: %s" % exc, file=sys.stderr)
        return 2

    report = guard.scan(root, blocked)

    if report.leaked:
        for match in report.matches:
            print(
                "ABORT: leak in %s at line %d (hash_prefix=%s)"
                % (match.path, match.line, match.hash_prefix),
                file=sys.stderr,
            )
        print(
            "verify_no_leak: commit aborted, %d leak(s) found"
            % len(report.matches),
            file=sys.stderr,
        )
        return 1

    print(
        "verify_no_leak: clean (%d files scanned, %d hashes compared)"
        % (report.files_scanned, report.hashes_compared)
    )
    return 0


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)
    return run(args.root, args.registry)


if __name__ == "__main__":
    sys.exit(main())
