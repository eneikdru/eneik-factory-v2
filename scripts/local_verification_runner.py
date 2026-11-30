"""Local verification runner.

Mirrors the CI audit path (scripts/audit_pr.py) so that a leaking change
fails locally with the same exit code and the same referenced report path
as it would in CI. The runner fails closed if the guard is missing,
disabled, or returns an unexpected code.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import List, Optional, Sequence

_SCRIPT_DIR = Path(__file__).resolve().parent
if str(_SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPT_DIR))

from leak_guard_gate import (  # noqa: E402
    GATE_PASS,
    run_leak_guard_gate,
)


def _default_targets() -> List[str]:
    candidates = ["src", "scripts", "docs", "frontend"]
    return [c for c in candidates if Path(c).exists()]


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Run local verification, including the leak guard gate."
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
            "local_verification_runner: no targets to scan; failing closed",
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
            f"local_verification_runner: verification failed - {result.message}",
            file=sys.stderr,
        )
        return result.exit_code

    print("local_verification_runner: verification passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
