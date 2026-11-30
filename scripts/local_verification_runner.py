#!/usr/bin/env python3
"""Local verification runner.

Mirrors the CI leak-guard gate so that a leaking change fails locally with the
same exit code and the same referenced report path as the CI path.

Fail-closed contract:
  * guard script missing            -> exit 2
  * guard disabled (env flag)       -> exit 2
  * guard returns unexpected code   -> exit 2
  * guard returns non-zero          -> propagate that non-zero code
  * guard returns 0                 -> exit 0, record verdict + duration
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_PATH = Path("scripts/entity_leak_guard.py")
DEFAULT_REPORT = Path("target/entity-leak-guard-report.json")
SUMMARY_PATH = Path("target/local-verification-summary.json")


def _fail(message: str, code: int = 2) -> int:
    print(f"[local-verification] FAIL-CLOSED: {message}", file=sys.stderr)
    return code


def run_guard(report_path: Path) -> int:
    if os.environ.get("ENEIK_DISABLE_LEAK_GUARD") == "1":
        return _fail("leak guard is disabled via ENEIK_DISABLE_LEAK_GUARD")

    if not GUARD_PATH.is_file():
        return _fail(f"guard script not found at {GUARD_PATH}")

    report_path.parent.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    try:
        completed = subprocess.run(
            [sys.executable, str(GUARD_PATH), "--report", str(report_path)],
            check=False,
        )
    except OSError as exc:
        return _fail(f"could not execute guard: {exc}")
    duration_ms = int((time.monotonic() - started) * 1000)

    rc = completed.returncode
    if rc == 0:
        verdict = "pass"
    elif rc == 1:
        verdict = "fail"
    else:
        return _fail(f"guard returned unexpected exit code {rc}")

    summary = {
        "guard": "entity_leak_guard",
        "verdict": verdict,
        "exit_code": rc,
        "duration_ms": duration_ms,
        "report_path": str(report_path),
    }
    SUMMARY_PATH.parent.mkdir(parents=True, exist_ok=True)
    SUMMARY_PATH.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")

    if rc != 0:
        print(
            f"[local-verification] leak guard failed (exit {rc}); "
            f"see {report_path}",
            file=sys.stderr,
        )
    else:
        print(
            f"[local-verification] leak guard passed in {duration_ms} ms; "
            f"report at {report_path}"
        )
    return rc


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Local verification runner")
    parser.add_argument(
        "--report",
        default=str(DEFAULT_REPORT),
        help="path to the leak guard report",
    )
    args = parser.parse_args(argv)
    return run_guard(Path(args.report))


if __name__ == "__main__":
    raise SystemExit(main())
