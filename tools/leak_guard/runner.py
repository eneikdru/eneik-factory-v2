"""Local verification runner for the entity leak guard.

Operator journey: run the runner on a repository containing a leak; the run
aborts before commit and the operator sees the offending file and line
without the blocked value being printed.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from typing import List, Optional, Sequence

from tools.leak_guard.guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_USAGE,
    GuardConfig,
    GuardResult,
)
from tools.leak_guard.registry import AnonymisationRegistry, audit_guard_result

DEFAULT_REGISTRY = "tools/leak_guard/blocked_registry.tsv"


def _staged_files(repo_root: str) -> List[str]:
    """Return staged file paths relative to ``repo_root``."""
    completed = subprocess.run(
        ["git", "diff", "--cached", "--name-only", "--diff-filter=ACMR"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if completed.returncode != 0:
        return []
    return [line for line in completed.stdout.splitlines() if line.strip()]


def run(
    repo_root: str,
    registry_path: str,
    files: Optional[Sequence[str]] = None,
    config: Optional[GuardConfig] = None,
) -> GuardResult:
    """Run the guard over ``files`` (or staged files) under ``repo_root``."""
    cfg = config or GuardConfig.from_env()
    registry = AnonymisationRegistry(cfg)
    registry_full = os.path.join(repo_root, registry_path)
    if os.path.exists(registry_full):
        with open(registry_full, "r", encoding="utf-8") as handle:
            registry.load_from_lines(handle.readlines())
    guard = registry.build_guard()
    targets = list(files) if files is not None else _staged_files(repo_root)
    absolute = [os.path.join(repo_root, path) for path in targets]
    existing = [path for path in absolute if os.path.isfile(path)]
    return guard.scan_files(existing)


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Entity leak guard")
    parser.add_argument("--repo-root", default=".")
    parser.add_argument("--registry", default=DEFAULT_REGISTRY)
    parser.add_argument("files", nargs="*")
    args = parser.parse_args(argv)

    try:
        result = run(
            repo_root=args.repo_root,
            registry_path=args.registry,
            files=args.files or None,
        )
    except OSError as exc:
        sys.stderr.write("leak-guard: usage error: {0}\n".format(exc))
        return EXIT_USAGE

    outcome = audit_guard_result(result)
    if outcome.allowed:
        sys.stdout.write(result.render() + "\n")
        return EXIT_CLEAN
    sys.stderr.write(result.render() + "\n")
    sys.stderr.write("leak-guard: aborting before commit\n")
    return EXIT_LEAK


if __name__ == "__main__":
    raise SystemExit(main())
