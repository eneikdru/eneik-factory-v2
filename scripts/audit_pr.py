#!/usr/bin/env python3
"""PR audit entry point.

Runs the blind SHA-256 leak guard as a hard blocking gate. Any non-zero exit
from the guard fails the audit, so a leaked blocked name can never be merged.

Usage:
    python scripts/audit_pr.py [--root .] [--manifest PATH]

Exit codes:
    0  audit passed
    1  audit failed (leak guard blocked)
    2  audit could not run (configuration error)
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Sequence

# Import the guard as a module so the audit and the guard share one
# implementation rather than shelling out to a copy.
_SCRIPTS_DIR = Path(__file__).resolve().parent
if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

import entity_leak_guard  # noqa: E402  (path set up above)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit with leak guard gate.")
    parser.add_argument("--root", default=".", help="repository root (default: .)")
    parser.add_argument(
        "--manifest",
        default=None,
        help="path to a JSON manifest of blocked SHA-256 digests",
    )
    args = parser.parse_args(argv)

    root = Path(args.root)
    manifest = Path(args.manifest) if args.manifest else None

    try:
        blocked = entity_leak_guard.load_blocked_hashes(manifest)
    except entity_leak_guard.GuardConfigError as exc:
        print(f"audit_pr: configuration error: {exc}", file=sys.stderr)
        return 2

    report = entity_leak_guard.run_scan(
        root, blocked, entity_leak_guard.DEFAULT_TARGETS
    )
    print(entity_leak_guard._format_human(report))

    if not report.clean:
        print("audit_pr: FAILED - leak guard blocked the change", file=sys.stderr)
        return 1

    print("audit_pr: PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
