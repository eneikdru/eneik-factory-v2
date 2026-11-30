#!/usr/bin/env python3
"""PR audit entrypoint.

Runs the mandatory pre-PR checks and, as a hard blocking gate, the entity
leak guard. The guard is fail-closed: if it is missing, disabled, or returns
an unexpected exit code, the audit aborts with a non-zero exit before any PR
is opened.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
from pathlib import Path
from typing import Any, Dict, List, Optional

REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
DEFAULT_REPORT = REPO_ROOT / "build" / "reports" / "entity-leak-guard.json"

# Exit codes the guard is allowed to return.
GUARD_PASS = 0
GUARD_LEAK = 1


def _guard_command(guard_path: Path, report_path: Path) -> List[str]:
    return [sys.executable, str(guard_path), "--report", str(report_path)]


def run_leak_guard(
    guard_path: Path = DEFAULT_GUARD,
    report_path: Path = DEFAULT_REPORT,
    timeout: int = 300,
) -> Dict[str, Any]:
    """Invoke the entity leak guard and classify its outcome.

    Returns a dict with keys: verdict ("pass" | "leak" | "error"),
    exit_code, duration_seconds, report_path, message.
    """
    started = time.monotonic()
    result: Dict[str, Any] = {
        "verdict": "error",
        "exit_code": None,
        "duration_seconds": 0.0,
        "report_path": str(report_path),
        "message": "",
    }

    if not guard_path.is_file():
        result["duration_seconds"] = round(time.monotonic() - started, 3)
        result["message"] = (
            f"entity leak guard not found at {guard_path}; failing closed"
        )
        return result

    report_path.parent.mkdir(parents=True, exist_ok=True)

    try:
        completed = subprocess.run(
            _guard_command(guard_path, report_path),
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            timeout=timeout,
            check=False,
        )
    except subprocess.TimeoutExpired:
        result["duration_seconds"] = round(time.monotonic() - started, 3)
        result["message"] = (
            f"entity leak guard timed out after {timeout}s; failing closed"
        )
        return result
    except OSError as exc:
        result["duration_seconds"] = round(time.monotonic() - started, 3)
        result["message"] = f"entity leak guard could not be executed: {exc}"
        return result

    result["duration_seconds"] = round(time.monotonic() - started, 3)
    result["exit_code"] = completed.returncode

    if completed.returncode == GUARD_PASS:
        result["verdict"] = "pass"
        result["message"] = "entity leak guard passed"
    elif completed.returncode == GUARD_LEAK:
        result["verdict"] = "leak"
        result["message"] = (
            "entity leak guard detected a blocked token; see report at "
            f"{report_path}"
        )
    else:
        result["verdict"] = "error"
        result["message"] = (
            "entity leak guard returned unexpected exit code "
            f"{completed.returncode}; failing closed. See report at {report_path}"
        )

    stderr = (completed.stderr or "").strip()
    if stderr and result["verdict"] != "pass":
        result["message"] = f"{result['message']} ({stderr})"

    return result


def _write_summary(summary_path: Optional[Path], summary: Dict[str, Any]) -> None:
    if summary_path is None:
        return
    summary_path.parent.mkdir(parents=True, exist_ok=True)
    summary_path.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Audit a change before opening a PR.")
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

    guard_result = run_leak_guard(Path(args.guard), Path(args.report))

    summary = {
        "gate": "entity_leak_guard",
        "verdict": guard_result["verdict"],
        "exit_code": guard_result["exit_code"],
        "duration_seconds": guard_result["duration_seconds"],
        "report_path": guard_result["report_path"],
        "message": guard_result["message"],
    }
    _write_summary(Path(args.summary) if args.summary else None, summary)

    print(
        "entity_leak_guard: "
        f"verdict={guard_result['verdict']} "
        f"exit_code={guard_result['exit_code']} "
        f"duration={guard_result['duration_seconds']}s "
        f"report={guard_result['report_path']}"
    )

    if guard_result["verdict"] != "pass":
        print(guard_result["message"], file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    sys.exit(main())
