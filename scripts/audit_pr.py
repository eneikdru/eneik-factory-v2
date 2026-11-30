#!/usr/bin/env python3
"""PR audit gate: runs the entity leak guard as a hard blocking step.

Exit codes:
  0 - clean tree, PR step allowed
  1 - leak detected, PR step refused
  2 - guard could not run (missing inputs)
"""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path


def _run_guard(repo_root: Path, guard: Path, blocked: Path, scan_root: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(guard), "--blocked", str(blocked), "--scan-root", str(scan_root)],
        cwd=str(repo_root),
        capture_output=True,
        text=True,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Audit a PR tree for entity leaks.")
    parser.add_argument("--repo-root", default=".", help="Repository root to audit")
    parser.add_argument("--guard", default="scripts/entity_leak_guard.py")
    parser.add_argument("--blocked", default="docs/factory-2.0/blocked_hashes.json")
    parser.add_argument("--scan-root", default=".")
    parser.add_argument("--report", default=None, help="Optional path to write JSON report")
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    guard = (repo_root / args.guard).resolve()
    blocked = (repo_root / args.blocked).resolve()
    scan_root = (repo_root / args.scan_root).resolve()

    if not guard.exists() or not blocked.exists():
        print("audit_pr: guard or blocked-hash file missing", file=sys.stderr)
        return 2

    proc = _run_guard(repo_root, guard, blocked, scan_root)
    if proc.stdout:
        sys.stdout.write(proc.stdout)
    if proc.stderr:
        sys.stderr.write(proc.stderr)

    if args.report:
        report_path = Path(args.report)
        report_path.parent.mkdir(parents=True, exist_ok=True)
        try:
            payload = json.loads(proc.stdout) if proc.stdout.strip().startswith("{") else {
                "exit_code": proc.returncode,
                "stdout": proc.stdout,
            }
        except json.JSONDecodeError:
            payload = {"exit_code": proc.returncode, "stdout": proc.stdout}
        report_path.write_text(json.dumps(payload, indent=2, sort_keys=True))

    if proc.returncode != 0:
        print("audit_pr: PR step REFUSED (leak detected)", file=sys.stderr)
        return 1

    print("audit_pr: PR step allowed (no leaks)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
