#!/usr/bin/env python3
"""PR audit entrypoint.

Runs the blocking gates that must pass before a change is accepted. The
entity leak guard is a hard blocking gate: a non-zero result from it fails
this audit.
"""

from __future__ import annotations

import subprocess
import sys
from typing import Sequence


def run_entity_leak_guard(roots: Sequence[str]) -> int:
    """Invoke the blind leak guard as a blocking gate."""
    cmd = [sys.executable, "scripts/entity_leak_guard.py", *roots]
    completed = subprocess.run(cmd, check=False)
    return completed.returncode


def main(argv: Sequence[str] | None = None) -> int:
    roots = list(sys.argv[1:] if argv is None else argv) or ["."]
    guard_rc = run_entity_leak_guard(roots)
    if guard_rc != 0:
        print(
            f"audit_pr: entity_leak_guard failed with exit code {guard_rc}",
            file=sys.stderr,
        )
        return guard_rc
    print("audit_pr: all gates passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
