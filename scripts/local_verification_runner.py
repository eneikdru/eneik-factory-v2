#!/usr/bin/env python3
"""Local verification runner.

Runs the same blocking entity leak guard as the PR audit gate so that a
leaking change fails locally with the same exit code and the same referenced
report path as it would in CI. The runner fails closed when the guard is
missing, disabled, or returns an unexpected code.

Exit codes mirror scripts/audit_pr.py:
    0  guard ran and reported a clean change
    1  guard ran and reported a leak (blocked token found)
    2  guard could not be run or returned an unexpected code (fail closed)
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import audit_pr  # noqa: E402  (local sibling module, resolved above)


class LocalVerificationRunner:
    """Runs the blocking verification gates for a local change."""

    def __init__(self, repo_root: Path, report_path: Path) -> None:
        self.repo_root = repo_root
        self.report_path = report_path

    def run(self) -> int:
        verdict = audit_pr.run_guard(self.repo_root, self.report_path)
        audit_pr.write_summary(self.report_path, verdict)

        if verdict["status"] == "clean":
            print(
                "local verification: PASS "
                f"(entity leak guard duration={verdict['duration_seconds']}s, "
                f"report={self.report_path})"
            )
            return audit_pr.EXIT_CLEAN

        if verdict["status"] == "leak":
            print(
                "local verification: FAILED - a blocked token was detected. "
                f"See guard report: {self.report_path}",
                file=sys.stderr,
            )
            return audit_pr.EXIT_LEAK

        print(
            "local verification: FAILED - the entity leak guard is unavailable, "
            f"the gate fails closed. See guard report: {self.report_path}",
            file=sys.stderr,
        )
        return audit_pr.EXIT_GUARD_UNAVAILABLE


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Local verification runner with a blocking leak guard.")
    parser.add_argument("--repo-root", default=".", help="Repository root (default: current directory).")
    parser.add_argument(
        "--report",
        default=str(audit_pr.DEFAULT_REPORT_PATH),
        help="Path of the guard report referenced in failure messages.",
    )
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    report_path = Path(args.report)
    if not report_path.is_absolute():
        report_path = repo_root / report_path

    return LocalVerificationRunner(repo_root, report_path).run()


if __name__ == "__main__":
    raise SystemExit(main())
