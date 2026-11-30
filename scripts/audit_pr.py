#!/usr/bin/env python3
"""Blocking PR audit gate.

Runs the entity leak guard as a hard blocking step. Fails closed: if the guard
is missing, not executable, or returns an unexpected exit code, this script
exits non-zero instead of passing silently.

Exit codes:
  0  guard passed (clean change)
  1  guard detected a leak (blocked token present)
  2  guard missing / disabled / unexpected code (fail closed)
"""

from __future__ import annotations

import os
import subprocess
import sys
import time

GUARD_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")
REPORT_PATH = "entity-leak-guard-report.json"


def _fail_closed(reason: str) -> int:
    sys.stderr.write(
        "entity leak guard gate FAILED CLOSED: %s\n"
        "See guard report: %s\n" % (reason, REPORT_PATH)
    )
    return 2


def main() -> int:
    if not os.path.isfile(GUARD_PATH):
        return _fail_closed("guard script not found at %s" % GUARD_PATH)

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, GUARD_PATH],
            capture_output=True,
            text=True,
        )
    except OSError as exc:
        return _fail_closed("guard could not be executed: %s" % exc)
    duration_ms = int((time.monotonic() - started) * 1000)

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    code = completed.returncode
    if code == 0:
        sys.stdout.write(
            "entity leak guard gate PASSED (verdict=clean, duration_ms=%d, report=%s)\n"
            % (duration_ms, REPORT_PATH)
        )
        return 0
    if code == 1:
        sys.stderr.write(
            "entity leak guard gate BLOCKED: leaking change detected.\n"
            "See guard report: %s\n" % REPORT_PATH
        )
        return 1
    return _fail_closed("guard returned unexpected exit code %d" % code)


if __name__ == "__main__":
    sys.exit(main())
