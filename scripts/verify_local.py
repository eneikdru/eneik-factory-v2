#!/usr/bin/env python3
"""Local verification runner for the anonymisation leak-guard gate.

Operator journey: run against a repository containing a leak. The run aborts
before commit and prints the offending file and line, never the blocked value.
"""

from __future__ import annotations

import argparse
import os
import sys
from typing import List, Optional

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src"))

from anonymisation.audit import verdict_for  # noqa: E402
from anonymisation.leak_guard import (  # noqa: E402
    EXIT_CLEAN,
    GuardResult,
    load_blocked_digests,
    scan_text,
)

_SKIP_DIRS = {".git", "node_modules", "__pycache__", ".venv", "venv"}


def _iter_files(root: str) -> List[str]:
    paths: List[str] = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in _SKIP_DIRS)
        for name in sorted(filenames):
            paths.append(os.path.join(dirpath, name))
    return paths


def run(root: str, blocked_file: str, salt: str) -> GuardResult:
    """Scan a repository root and return the aggregate guard result."""

    with open(blocked_file, "r", encoding="utf-8") as handle:
        digests, malformed = load_blocked_digests(handle, salt)

    result = GuardResult(malformed_lines=list(malformed))
    for path in _iter_files(root):
        try:
            with open(path, "r", encoding="utf-8", errors="ignore") as handle:
                text = handle.read()
        except OSError:
            continue
        rel = os.path.relpath(path, root)
        result.findings.extend(scan_text(rel, text, digests, salt))
    return result


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Anonymisation leak-guard local runner")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--blocked", required=True, help="blocked-token file")
    parser.add_argument("--salt", required=True, help="digest salt")
    args = parser.parse_args(argv)

    result = run(args.root, args.blocked, args.salt)
    verdict = verdict_for(result)

    if verdict.allowed:
        print("leak-guard: clean")
        return EXIT_CLEAN

    print("leak-guard: ABORT before commit - %s" % verdict.reason)
    for location in verdict.offending:
        print("  offending: %s" % location)
    return result.exit_code


if __name__ == "__main__":
    raise SystemExit(main())
