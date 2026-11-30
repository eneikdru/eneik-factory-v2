#!/usr/bin/env python3
"""Local verification runner.

Runs the same blocking gates that CI runs, in the same order, so that a
leaking change fails locally with the same exit code and the same report
path as it would in CI. Fail-closed: if the guard is missing, disabled, or
returns an unexpected exit code, this runner fails instead of passing.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_SCRIPT = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("target/entity-leak-guard-report.json")

# Exit codes the guard is allowed to return.
GUARD_PASS = 0
GUARD_FAIL = 1


def _run_guard(report_path: Path) -> tuple[int, float]:
    """Invoke the leak guard and return (exit_code, duration_seconds).

    Fail-closed: a missing guard script is treated as a hard failure.
    """
    if not GUARD_SCRIPT.is_file():
        print(
            f"[local-verify] FAIL: leak guard missing at {GUARD_SCRIPT}",
            file=sys.stderr,
        )
        return GUARD_FAIL, 0.0

    report_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, str(GUARD_SCRIPT), "--report", str(report_path)]
    started = time.monotonic()
    try:
        proc = subprocess.run(cmd, check=False)
    except OSError as exc:
        print(f"[local-verify] FAIL: could not execute guard: {exc}", file=sys.stderr)
        return GUARD_FAIL, time.monotonic() - started
    duration = time.monotonic() - started
    return proc.returncode, duration


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run local verification gates.")
    parser.add_argument(
        "--report",
        type=Path,
        default=DEFAULT_REPORT,
        help="Path to the leak guard report (must match CI).",
    )
    args = parser.parse_args(argv)

    report_path: Path = args.report

    code, duration = _run_guard(report_path)

    if code == GUARD_PASS:
        verdict = "PASS"
    elif code == GUARD_FAIL:
        verdict = "FAIL"
    else:
        # Unexpected exit code: fail closed rather than passing silently.
        verdict = f"FAIL (unexpected guard exit code {code})"
        code = GUARD_FAIL

    summary = {
        "gate": "entity_leak_guard",
        "verdict": verdict,
        "exit_code": code,
        "duration_seconds": round(duration, 3),
        "report": str(report_path),
    }
    print("[local-verify] " + json.dumps(summary, sort_keys=True))

    if code != GUARD_PASS:
        print(
            f"[local-verify] Blocking gate failed. See report: {report_path}",
            file=sys.stderr,
        )
        return code

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
