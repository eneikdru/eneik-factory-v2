#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI audit gate locally so a leaking change fails with the same exit
code and the same referenced report path as the CI path. Fails closed when the
guard is missing, disabled, or returns an unexpected exit code.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path(__file__).resolve().parent / "entity_leak_guard.py"
DEFAULT_REPORT = Path("build") / "entity-leak-guard-report.json"
EXPECTED_PASS_CODE = 0
EXPECTED_FAIL_CODE = 1


class LocalVerificationRunner:
    def __init__(self, report_path: Path) -> None:
        self.report_path = report_path

    def run(self) -> int:
        if not GUARD_SCRIPT.is_file():
            print(
                f"[local-verify] FAIL-CLOSED: entity leak guard not found at {GUARD_SCRIPT}",
                file=sys.stderr,
            )
            return 127

        self.report_path.parent.mkdir(parents=True, exist_ok=True)
        started = time.monotonic()
        try:
            completed = subprocess.run(
                [sys.executable, str(GUARD_SCRIPT), "--report", str(self.report_path)],
                check=False,
            )
        except OSError as exc:
            print(
                f"[local-verify] FAIL-CLOSED: could not execute guard: {exc}",
                file=sys.stderr,
            )
            return 126
        duration = time.monotonic() - started

        if completed.returncode == EXPECTED_PASS_CODE:
            print(
                f"[local-verify] PASS: entity leak guard verdict=pass "
                f"duration={duration:.3f}s report={self.report_path}"
            )
            return 0

        if completed.returncode == EXPECTED_FAIL_CODE:
            print(
                f"[local-verify] BLOCKED: entity leak guard detected a leak "
                f"(exit={completed.returncode}) report={self.report_path}",
                file=sys.stderr,
            )
            return completed.returncode

        print(
            f"[local-verify] FAIL-CLOSED: entity leak guard returned unexpected exit "
            f"code {completed.returncode}; see report={self.report_path}",
            file=sys.stderr,
        )
        return 2


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Local verification runner")
    parser.add_argument(
        "--report",
        type=Path,
        default=DEFAULT_REPORT,
        help="Path to the entity leak guard report",
    )
    args = parser.parse_args(argv)
    return LocalVerificationRunner(args.report).run()


if __name__ == "__main__":
    sys.exit(main())
