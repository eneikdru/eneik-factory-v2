#!/usr/bin/env python3
"""PR audit entry point.

Runs the entity leak guard as a hard blocking gate over the files passed on
the command line (or the repository source tree by default).
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Sequence

import entity_leak_guard

REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SCAN_DIRS = [REPO_ROOT / "src", REPO_ROOT / "docs", REPO_ROOT / "scripts"]


def collect_default_paths() -> list[Path]:
    paths: list[Path] = []
    for directory in DEFAULT_SCAN_DIRS:
        if directory.is_dir():
            paths.extend(sorted(p for p in directory.rglob("*") if p.is_file()))
    return paths


def main(argv: Sequence[str] | None = None) -> int:
    args = list(argv if argv is not None else sys.argv[1:])
    paths = [Path(a) for a in args] if args else collect_default_paths()

    blocked = entity_leak_guard.load_blocked_tokens()
    hits = entity_leak_guard.scan_paths(paths, blocked)
    if hits:
        for token in sorted(set(hits)):
            print(f"audit_pr: BLOCKED entity token detected: {token}", file=sys.stderr)
        print("audit_pr: FAILED - entity leak guard blocked this change", file=sys.stderr)
        return 1

    print(f"audit_pr: PASSED - entity leak guard clean over {len(paths)} files")
    return 0


if __name__ == "__main__":
    sys.exit(main())
