"""Local verification runner for the pre-commit leak check.

Usage:

    python -m tools.leakguard.runner --registry <registry-file> --salt <salt> <paths...>

The runner aborts before commit (non-zero exit) when a leak is found and prints
the offending file and line number. It never prints the blocked value.
"""

from __future__ import annotations

import argparse
import sys
from typing import List, Sequence, Tuple

from tools.leakguard.audit import AuditOutcome, evaluate_branch
from tools.leakguard.guard import LeakGuard
from tools.leakguard.registry import AnonymisationRegistry


def _read_lines(path: str) -> List[str]:
    with open(path, "r", encoding="utf-8", errors="replace") as handle:
        return handle.read().splitlines()


def run(registry_path: str, salt: str, paths: Sequence[str]) -> int:
    with open(registry_path, "r", encoding="utf-8") as handle:
        registry = AnonymisationRegistry.parse(handle.read().splitlines())
    guard = LeakGuard(salt=salt, digests=registry.digests)
    files: List[Tuple[str, Sequence[str]]] = [(p, _read_lines(p)) for p in paths]
    verdict = evaluate_branch(guard, files, registry.malformed)
    if verdict.outcome is AuditOutcome.BLOCKED:
        for path, line_number in verdict.offending:
            print(f"LEAK: {path}:{line_number}", file=sys.stderr)
        print("Aborting before commit: blocked token detected.", file=sys.stderr)
    elif verdict.outcome is AuditOutcome.MALFORMED:
        for diagnostic in verdict.diagnostics:
            print(f"MALFORMED REGISTRY: {diagnostic}", file=sys.stderr)
        print("Aborting before commit: registry is malformed.", file=sys.stderr)
    else:
        print("Leak guard: clean.")
    return verdict.exit_code


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Local anonymisation leak guard")
    parser.add_argument("--registry", required=True)
    parser.add_argument("--salt", required=True)
    parser.add_argument("paths", nargs="+")
    args = parser.parse_args(argv)
    return run(args.registry, args.salt, args.paths)


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
