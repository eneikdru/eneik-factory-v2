#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI audit path locally: the entity leak guard is a hard blocking
gate with the same exit code and the same referenced report path as the CI
runner. Missing, disabled, or unexpected guard outcomes fail closed.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional

REPO_ROOT = Path(__file__).resolve().parent.parent
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from scripts.audit_pr import DEFAULT_GUARD, DEFAULT_REPORT, run_leak_guard  # noqa: E402


class LocalVerificationRunner:
    """Runs the local verification gates, starting with the leak guard."""

    def __init__(
        self,
        guard_path: Path = DEFAULT_GUARD,
        report_path: Path = DEFAULT_REPORT,
        summary_path: Optional[Path] = None,
    ) -> None:
        self.guard_path = guard_path
        self.report_path = report_path
        self.summary_path = summary_path

    def run(self) -> Dict[str, Any]:
        guard_result = run_leak_guard(self.guard_path, self.report_path)
        summary = {
            "gate": "entity_leak_guard",
            "verdict": guard_result["verdict"],
            "exit_code": guard_result["exit_code"],
            "duration_seconds": guard_result["duration_seconds"],
            "report_path": guard_result["report_path"],
            "message": guard_result["message"],
        }
        if self.summary_path is not None:
            self.summary_path.parent.mkdir(parents=True, exist_ok=True)
            self.summary_path.write_text(
                json.dumps(summary, indent=2) + "\n", encoding="utf-8"
            )
        return summary


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Run local verification gates.")
    parser.add_argument(
        "--guard",
        default=os.environ.get("ENTITY_LEAK_GUARD", str(DEFAULT_GUARD)),
        help="Path to the entity leak guard script.",
    )
    parser.add_argument(
        "--report",
        default=os.environ.get("ENTITY_LEAK_GUARD_REPORT", str(DEFAULT_REPORT)),
        help="Path where the guard writes its report.",
    )
    parser.add_argument(
        "--summary",
        default=None,
        help="Optional path to write the verification summary JSON.",
    )
    args = parser.parse_args(argv)

    runner = LocalVerificationRunner(
        guard_path=Path(args.guard),
        report_path=Path(args.report),
        summary_path=Path(args.summary) if args.summary else None,
    )
    summary = runner.run()

    print(
        "entity_leak_guard: "
        f"verdict={summary['verdict']} "
        f"exit_code={summary['exit_code']} "
        f"duration={summary['duration_seconds']}s "
        f"report={summary['report_path']}"
    )

    if summary["verdict"] != "pass":
        print(summary["message"], file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    sys.exit(main())
