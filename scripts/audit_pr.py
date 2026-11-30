#!/usr/bin/env python3
"""PR audit entrypoint: runs the entity leak guard as a hard blocking gate.

Exit codes:
  0  guard passed (clean change)
  1  guard detected a leak (blocked token present)
  2  guard is missing, disabled, or returned an unexpected code (fail closed)

The guard report is always written to a single canonical path so that the CI
path and the local LocalVerificationRunner path reference the exact same file.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD_SCRIPT = REPO_ROOT / "scripts" / "entity_leak_guard.py"
REPORT_PATH = REPO_ROOT / "build" / "reports" / "entity-leak-guard.json"

EXIT_OK = 0
EXIT_LEAK = 1
EXIT_GUARD_UNAVAILABLE = 2


def _write_report(verdict: str, exit_code: int, duration_ms: int, detail: str) -> None:
    REPORT_PATH.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "verdict": verdict,
        "exit_code": exit_code,
        "duration_ms": duration_ms,
        "detail": detail,
        "report_path": str(REPORT_PATH.relative_to(REPO_ROOT)),
    }
    REPORT_PATH.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def run_guard() -> int:
    if os.environ.get("ENTITY_LEAK_GUARD_DISABLED") == "1":
        _write_report("guard_disabled", EXIT_GUARD_UNAVAILABLE, 0, "ENTITY_LEAK_GUARD_DISABLED=1")
        print(f"entity leak guard is disabled; failing closed. report: {REPORT_PATH}", file=sys.stderr)
        return EXIT_GUARD_UNAVAILABLE

    if not GUARD_SCRIPT.is_file():
        _write_report("guard_missing", EXIT_GUARD_UNAVAILABLE, 0, f"missing {GUARD_SCRIPT}")
        print(f"entity leak guard script missing at {GUARD_SCRIPT}; failing closed. report: {REPORT_PATH}", file=sys.stderr)
        return EXIT_GUARD_UNAVAILABLE

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(GUARD_SCRIPT)],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
        )
    except OSError as exc:
        duration_ms = int((time.monotonic() - started) * 1000)
        _write_report("guard_error", EXIT_GUARD_UNAVAILABLE, duration_ms, str(exc))
        print(f"entity leak guard could not be executed: {exc}; failing closed. report: {REPORT_PATH}", file=sys.stderr)
        return EXIT_GUARD_UNAVAILABLE

    duration_ms = int((time.monotonic() - started) * 1000)
    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    if completed.returncode == 0:
        _write_report("pass", EXIT_OK, duration_ms, "guard reported no leaks")
        print(f"entity leak guard passed in {duration_ms}ms; report: {REPORT_PATH}")
        return EXIT_OK

    if completed.returncode == 1:
        _write_report("leak_detected", EXIT_LEAK, duration_ms, "guard reported a blocked token")
        print(f"entity leak guard detected a leak; aborting before PR. report: {REPORT_PATH}", file=sys.stderr)
        return EXIT_LEAK

    _write_report(
        "unexpected_exit",
        EXIT_GUARD_UNAVAILABLE,
        duration_ms,
        f"guard exited with unexpected code {completed.returncode}",
    )
    print(
        f"entity leak guard returned unexpected code {completed.returncode}; failing closed. report: {REPORT_PATH}",
        file=sys.stderr,
    )
    return EXIT_GUARD_UNAVAILABLE


def main() -> int:
    return run_guard()


if __name__ == "__main__":
    sys.exit(main())
