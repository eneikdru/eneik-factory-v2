#!/usr/bin/env python3
"""PR audit gate.

Runs the entity leak guard as a hard blocking step before a PR may be opened.
The gate fails closed: if the guard is missing, disabled, or returns an
unexpected exit code, the audit aborts with a non-zero exit instead of
passing silently.

Exit codes:
    0  guard ran and reported a clean change
    1  guard ran and reported a leak (blocked token found)
    2  guard could not be run or returned an unexpected code (fail closed)
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
from pathlib import Path

GUARD_RELATIVE_PATH = Path("scripts") / "entity_leak_guard.py"
DEFAULT_REPORT_PATH = Path("build") / "reports" / "entity-leak-guard.json"

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_GUARD_UNAVAILABLE = 2


def _resolve_guard(repo_root: Path) -> Path:
    return repo_root / GUARD_RELATIVE_PATH


def _guard_is_disabled() -> bool:
    """A guard explicitly disabled by environment is treated as unavailable."""
    flag = os.environ.get("ENTITY_LEAK_GUARD_DISABLED", "").strip().lower()
    return flag in {"1", "true", "yes", "on"}


def run_guard(repo_root: Path, report_path: Path) -> dict:
    """Execute the leak guard and return a structured verdict.

    The returned dict always contains ``status`` (one of ``clean``, ``leak``,
    ``unavailable``), ``exit_code`` (the process exit code the caller should
    propagate) and ``duration_seconds``.
    """
    guard = _resolve_guard(repo_root)
    started = time.monotonic()

    if _guard_is_disabled():
        return {
            "status": "unavailable",
            "exit_code": EXIT_GUARD_UNAVAILABLE,
            "duration_seconds": round(time.monotonic() - started, 6),
            "report_path": str(report_path),
            "detail": "entity leak guard disabled via ENTITY_LEAK_GUARD_DISABLED",
        }

    if not guard.is_file():
        return {
            "status": "unavailable",
            "exit_code": EXIT_GUARD_UNAVAILABLE,
            "duration_seconds": round(time.monotonic() - started, 6),
            "report_path": str(report_path),
            "detail": f"entity leak guard not found at {guard}",
        }

    report_path.parent.mkdir(parents=True, exist_ok=True)
    command = [
        sys.executable,
        str(guard),
        "--report",
        str(report_path),
    ]

    try:
        completed = subprocess.run(
            command,
            cwd=str(repo_root),
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as exc:
        return {
            "status": "unavailable",
            "exit_code": EXIT_GUARD_UNAVAILABLE,
            "duration_seconds": round(time.monotonic() - started, 6),
            "report_path": str(report_path),
            "detail": f"entity leak guard could not be executed: {exc}",
        }

    duration = round(time.monotonic() - started, 6)

    if completed.returncode == EXIT_CLEAN:
        status = "clean"
        exit_code = EXIT_CLEAN
    elif completed.returncode == EXIT_LEAK:
        status = "leak"
        exit_code = EXIT_LEAK
    else:
        status = "unavailable"
        exit_code = EXIT_GUARD_UNAVAILABLE

    return {
        "status": status,
        "exit_code": exit_code,
        "duration_seconds": duration,
        "report_path": str(report_path),
        "guard_exit_code": completed.returncode,
        "stdout": completed.stdout.strip(),
        "stderr": completed.stderr.strip(),
    }


def write_summary(report_path: Path, verdict: dict) -> None:
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(verdict, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blocking PR audit gate for the entity leak guard.")
    parser.add_argument("--repo-root", default=".", help="Repository root (default: current directory).")
    parser.add_argument(
        "--report",
        default=str(DEFAULT_REPORT_PATH),
        help="Path of the guard report referenced in failure messages.",
    )
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    report_path = Path(args.report)
    if not report_path.is_absolute():
        report_path = repo_root / report_path

    verdict = run_guard(repo_root, report_path)
    write_summary(report_path, verdict)

    if verdict["status"] == "clean":
        print(
            "entity leak guard: PASS "
            f"(duration={verdict['duration_seconds']}s, report={report_path})"
        )
        return EXIT_CLEAN

    if verdict["status"] == "leak":
        print(
            "entity leak guard: BLOCKED - a blocked token was detected. "
            f"See guard report: {report_path}",
            file=sys.stderr,
        )
        return EXIT_LEAK

    print(
        "entity leak guard: UNAVAILABLE - the gate fails closed. "
        f"See guard report: {report_path}",
        file=sys.stderr,
    )
    return EXIT_GUARD_UNAVAILABLE


if __name__ == "__main__":
    raise SystemExit(main())
