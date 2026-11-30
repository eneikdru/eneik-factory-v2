#!/usr/bin/env python3
"""PR audit gate: runs the entity leak guard as a hard blocking step.

Exit codes:
  0  clean tree, PR step allowed
  1  leak detected, PR step refused
  2  guard could not run (missing catalogue / malformed input)
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Iterable, List, Sequence

# Import the guard by module path so tests can drive this script against a
# seeded leaking tree without installing anything.
_SCRIPTS_DIR = Path(__file__).resolve().parent
if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

import entity_leak_guard  # noqa: E402


DEFAULT_BLOCKED_HASHES = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_SCAN_ROOT = Path(".")


def _iter_python_sources(root: Path) -> Iterable[Path]:
    for path in sorted(root.rglob("*.py")):
        if ".git" in path.parts:
            continue
        yield path


def run_guard(scan_root: Path, blocked_hashes: Path) -> int:
    """Run the leak guard over scan_root. Returns the guard's exit code."""
    if not blocked_hashes.exists():
        print(f"audit_pr: blocked hash catalogue missing: {blocked_hashes}", file=sys.stderr)
        return 2
    try:
        return entity_leak_guard.main(
            ["--root", str(scan_root), "--blocked-hashes", str(blocked_hashes)]
        )
    except SystemExit as exc:  # guard calls sys.exit
        return int(exc.code or 0)
    except Exception as exc:  # malformed catalogue, unreadable tree, etc.
        print(f"audit_pr: guard failed to run: {exc}", file=sys.stderr)
        return 2


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="PR audit gate")
    parser.add_argument("--root", default=str(DEFAULT_SCAN_ROOT))
    parser.add_argument("--blocked-hashes", default=str(DEFAULT_BLOCKED_HASHES))
    args = parser.parse_args(argv)

    scan_root = Path(args.root)
    blocked_hashes = Path(args.blocked_hashes)

    code = run_guard(scan_root, blocked_hashes)
    if code != 0:
        print("audit_pr: PR step REFUSED (entity leak guard failed)", file=sys.stderr)
        return code if code in (1, 2) else 1

    print("audit_pr: PR step allowed (entity leak guard clean)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
