#!/usr/bin/env python3
"""PR audit gate: runs the entity leak guard as a hard blocking step.

Exit codes (shared contract with LocalVerificationRunner):
  0  - guard ran and reported a clean change
  1  - guard ran and reported a leak (blocked token found)
  2  - guard is missing, disabled, or returned an unexpected code (fail closed)

The guard report path is always printed on failure so both the CI path and the
local path point at the same artifact.
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD_SCRIPT = REPO_ROOT / "scripts" / "entity_leak_guard.py"
DEFAULT_REPORT = REPO_ROOT / "build" / "reports" / "entity-leak-guard.json"

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_GUARD_UNAVAILABLE = 2


def _report_path() -> Path:
    override = os.environ.get("ENTITY_LEAK_GUARD_REPORT")
    return Path(override) if override else DEFAULT_REPORT


def _fail_closed(reason: str) -> int:
    report = _report_path()
    print(f"[audit_pr] FAIL-CLOSED: {reason}", file=sys.stderr)
    print(f"[audit_pr] guard report: {report}", file=sys.stderr)
    return EXIT_GUARD_UNAVAILABLE


def run_leak_guard() -> int:
    """Invoke the leak guard and translate its outcome into the shared contract."""
    if os.environ.get("ENTITY_LEAK_GUARD_DISABLED") == "1":
        return _fail_closed("entity leak guard is explicitly disabled")

    if not GUARD_SCRIPT.is_file():
        return _fail_closed(f"entity leak guard not found at {GUARD_SCRIPT}")

    report = _report_path()
    report.parent.mkdir(parents=True, exist_ok=True)

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(GUARD_SCRIPT), "--report", str(report)],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as exc:
        return _fail_closed(f"could not execute entity leak guard: {exc}")
    duration_ms = int((time.monotonic() - started) * 1000)

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    code = completed.returncode
    if code == EXIT_CLEAN:
        print(
            f"[audit_pr] entity leak guard: PASS "
            f"(verdict=clean, duration_ms={duration_ms}, report={report})"
        )
        return EXIT_CLEAN
    if code == EXIT_LEAK:
        print(
            f"[audit_pr] entity leak guard: BLOCKED "
            f"(verdict=leak, duration_ms={duration_ms}, report={report})",
            file=sys.stderr,
        )
        print(
            "[audit_pr] aborting before opening PR: blocked token detected. "
            f"See guard report: {report}",
            file=sys.stderr,
        )
        return EXIT_LEAK

    return _fail_closed(
        f"entity leak guard returned unexpected exit code {code}"
    )


def main(argv: list[str] | None = None) -> int:
    del argv  # no CLI surface yet; the gate is intentionally argument-free
    return run_leak_guard()


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
