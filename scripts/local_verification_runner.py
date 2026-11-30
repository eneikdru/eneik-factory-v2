#!/usr/bin/env python3
"""LocalVerificationRunner.

Mirrors the CI blocking gate locally: invokes scripts/audit_pr.py so that the
local path and the CI path share the exact same exit code and referenced guard
report path. Fails closed when the audit gate is missing or misbehaves.
"""

from __future__ import annotations

import os
import subprocess
import sys
import time

AUDIT_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "audit_pr.py")
REPORT_PATH = "entity-leak-guard-report.json"


def _fail_closed(reason: str) -> int:
    sys.stderr.write(
        "LocalVerificationRunner FAILED CLOSED: %s\n"
        "See guard report: %s\n" % (reason, REPORT_PATH)
    )
    return 2


def main() -> int:
    if not os.path.isfile(AUDIT_PATH):
        return _fail_closed("audit gate not found at %s" % AUDIT_PATH)

    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, AUDIT_PATH],
            capture_output=True,
            text=True,
        )
    except OSError as exc:
        return _fail_closed("audit gate could not be executed: %s" % exc)
    duration_ms = int((time.monotonic() - started) * 1000)

    if completed.stdout:
        sys.stdout.write(completed.stdout)
    if completed.stderr:
        sys.stderr.write(completed.stderr)

    code = completed.returncode
    if code == 0:
        sys.stdout.write(
            "LocalVerificationRunner PASSED (verdict=clean, duration_ms=%d, report=%s)\n"
            % (duration_ms, REPORT_PATH)
        )
        return 0
    if code == 1:
        sys.stderr.write(
            "LocalVerificationRunner BLOCKED: leaking change detected.\n"
            "See guard report: %s\n" % REPORT_PATH
        )
        return 1
    return _fail_closed("audit gate returned unexpected exit code %d" % code)


if __name__ == "__main__":
    sys.exit(main())
