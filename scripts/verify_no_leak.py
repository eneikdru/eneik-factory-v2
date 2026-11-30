#!/usr/bin/env python3
"""Local verification runner: abort before commit if a leak is present.

This is the operator-facing entry point referenced by the end-to-end
acceptance criterion. It scans the staged file set (or an explicit path list)
with the blind SHA-256 guard and aborts with a non-zero exit code before any
commit can proceed. The offending file and line are printed; the blocked value
is never printed.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
from typing import List, Optional, Sequence

from entity_leak_guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_USAGE,
    RegistryError,
    format_report,
    load_registry,
    scan_file,
)


def staged_files() -> List[str]:
    """Return the list of staged file paths from git."""
    result = subprocess.run(
        ["git", "diff", "--cached", "--name-only", "--diff-filter=ACMR"],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return []
    return [line for line in result.stdout.splitlines() if line.strip()]


def run(
    registry_path: str,
    salt: str,
    paths: Sequence[str],
) -> int:
    """Run the guard over ``paths`` and return the process exit code."""
    try:
        with open(registry_path, "r", encoding="utf-8") as handle:
            registry = load_registry(handle, salt)
    except OSError as exc:
        print(f"verify_no_leak: cannot read registry: {exc.strerror}", file=sys.stderr)
        return EXIT_USAGE
    except RegistryError as exc:
        print(f"verify_no_leak: {exc}", file=sys.stderr)
        return EXIT_USAGE

    findings = []
    try:
        for path in paths:
            findings.extend(scan_file(path, registry, salt))
    except RegistryError as exc:
        print(f"verify_no_leak: {exc}", file=sys.stderr)
        return EXIT_USAGE

    if findings:
        print("verify_no_leak: ABORT - blocked entity detected, commit refused", file=sys.stderr)
        print(format_report(findings), file=sys.stderr)
        return EXIT_LEAK

    print("verify_no_leak: clean", file=sys.stdout)
    return EXIT_CLEAN


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Abort before commit on entity leak")
    parser.add_argument("--registry", required=True, help="path to digest registry")
    parser.add_argument("--salt", required=True, help="salt used to derive digests")
    parser.add_argument(
        "paths",
        nargs="*",
        help="files to scan; defaults to the staged file set",
    )
    args = parser.parse_args(argv)

    paths = list(args.paths) if args.paths else staged_files()
    return run(args.registry, args.salt, paths)


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
