#!/usr/bin/env python3
"""Local verification runner.

Executes the repository's local verification steps in order and stops at the
first failure. The blind SHA-256 leak guard is a hard blocking step.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from dataclasses import dataclass
from typing import Callable, Iterable, List, Sequence


@dataclass(frozen=True)
class Step:
    name: str
    command: Sequence[str]


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Local verification runner")
    parser.add_argument("--root", default=".", help="repository root (default: .)")
    parser.add_argument(
        "--blocked-hashes",
        default=os.path.join("docs", "factory-2.0", "blocked_hashes.json"),
        help="JSON file containing blocked SHA-256 digests",
    )
    return parser


def build_steps(root: str, blocked_hashes: str) -> List[Step]:
    scripts_dir = os.path.join(root, "scripts")
    return [
        Step(
            name="entity_leak_guard",
            command=[
                sys.executable,
                os.path.join(scripts_dir, "entity_leak_guard.py"),
                "--root",
                root,
                "--blocked-hashes",
                blocked_hashes,
            ],
        ),
    ]


def run_steps(steps: Sequence[Step], runner: Callable[[Sequence[str]], int] | None = None) -> int:
    execute = runner if runner is not None else _subprocess_runner
    for step in steps:
        print(f"local_verification_runner: running {step.name}")
        code = execute(step.command)
        if code != 0:
            print(
                f"local_verification_runner: {step.name} failed with exit {code}",
                file=sys.stderr,
            )
            return code
    print("local_verification_runner: all steps passed")
    return 0


def _subprocess_runner(command: Sequence[str]) -> int:
    return subprocess.run(list(command), check=False).returncode


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)

    blocked_path = args.blocked_hashes
    if not os.path.isabs(blocked_path):
        blocked_path = os.path.join(args.root, blocked_path)

    if not os.path.exists(blocked_path):
        print(
            f"local_verification_runner: blocked hash file not found: {blocked_path}",
            file=sys.stderr,
        )
        return 2

    return run_steps(build_steps(args.root, blocked_path))


if __name__ == "__main__":
    raise SystemExit(main())
