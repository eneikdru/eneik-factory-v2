#!/usr/bin/env python3
"""LocalVerificationRunner: local mirror of the CI PR audit gate.

Delegates to scripts/audit_pr.py so the local path and the CI path share the
same exit code and the same referenced guard report path. This is deliberate:
two independent implementations of the same gate would drift, and a drifted
local gate is a guard that is not reachable from its own defect.
"""

from __future__ import annotations

import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from scripts import audit_pr  # noqa: E402  (path bootstrap must run first)


class LocalVerificationRunner:
    """Runs the same blocking gate CI runs, with identical exit semantics."""

    def run(self) -> int:
        return audit_pr.run_leak_guard()


def main() -> int:
    return LocalVerificationRunner().run()


if __name__ == "__main__":
    raise SystemExit(main())
