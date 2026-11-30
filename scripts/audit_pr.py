"""PR audit entry point.

Runs the hard blocking entity leak guard before any PR is opened. If the
guard reports a leak, or cannot be run at all, the audit aborts with a
non-zero exit code and points at the guard report.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import List, Optional, Sequence

# Allow running as `python scripts/audit_pr.py` from the repo root.
_SCRIPT_DIR = Path(__file__).resolve().parent
if str(_SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPT_DIR))

from leak_guard_gate import (  # noqa: E402
    GATE_PASS,
    run_leak_guard_gate,
)


def _default_targets() -> List[str]:
    """Files the guard should scan by default.

    The guard is scoped to the tracked source and docs trees; it deliberately
    does not scan the whole working tree so that local build artifacts cannot
    mask a real leak.
    """

    candidates = ["src", "scripts", "docs", "frontend"]
    return [c for c in candidates if Path(c).exists()]


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Audit a change before opening a PR."
    )
    parser.add_argument(
        "targets",
        nargs="*",
        help="Files or directories to scan (default: tracked source trees).",
    )
    parser.add_argument(
        "--guard",
        default=None,
        help="Path to entity_leak_guard.py (default: scripts/entity_leak_guard.py).",
    )
    parser.add_argument(
        "--report",
        default=None,
        help="Path to write the guard report to.",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)
    targets = args.targets or _default_targets()

    if not targets:
        print(
            "audit_pr: no targets to scan; failing closed",
            file=sys.stderr,
        )
        return 2

    result = run_leak_guard_gate(
        targets,
        guard_path=Path(args.guard) if args.guard else None,
        report_path=Path(args.report) if args.report else None,
    )

    print(result.summary_line())

    if result.exit_code != GATE_PASS:
        print(
            f"audit_pr: aborting before opening PR - {result.message}",
            file=sys.stderr,
        )
        return result.exit_code

    print("audit_pr: leak guard passed; PR may be opened")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
