"""Local verification runner.

Executes the same blocking gates that CI runs, so a developer can reproduce a
CI failure locally. The leak guard is a hard gate: a non-zero result from it
fails the whole run.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Callable, Iterable, List, Tuple

import audit_pr


Gate = Tuple[str, Callable[[], int]]


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Run local verification gates.")
    parser.add_argument(
        "--blocked-hashes",
        required=True,
        type=Path,
        help="Path to the blocked-name digest file.",
    )
    parser.add_argument(
        "--root",
        action="append",
        dest="roots",
        type=Path,
        default=None,
        help="Root path to scan (repeatable). Defaults to the current directory.",
    )
    return parser


def run(argv: Iterable[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(list(argv) if argv is not None else None)
    roots: List[Path] = args.roots or [Path(".")]

    def leak_guard() -> int:
        audit_args: List[str] = ["--blocked-hashes", str(args.blocked_hashes)]
        for root in roots:
            audit_args.extend(["--root", str(root)])
        return audit_pr.run(audit_args)

    gates: List[Gate] = [("leak_guard", leak_guard)]
    failed = False
    for name, gate in gates:
        print(f"==> {name}")
        code = gate()
        if code != 0:
            print(f"local_verification_runner: gate '{name}' failed ({code})", file=sys.stderr)
            failed = True
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(run())
