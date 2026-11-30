"""Local verification runner: abort before commit if a leak is present.

Operator journey:
    python verify_no_leak.py --digest-file <file> <path> [<path> ...]

On a leak the runner prints the offending file and line number, never the
blocked value, and exits non-zero so a pre-commit hook aborts the commit.
"""

from __future__ import annotations

import sys
from typing import Optional, Sequence

from entity_leak_guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_USAGE,
    GuardConfigError,
    load_blocked_digests,
    scan_paths,
)


def run(argv: Optional[Sequence[str]] = None) -> int:
    args = list(sys.argv[1:] if argv is None else argv)
    if "--digest-file" not in args:
        sys.stderr.write(
            "usage: verify_no_leak.py --digest-file <file> <path> [<path> ...]\n"
        )
        return EXIT_USAGE
    position = args.index("--digest-file")
    if position + 1 >= len(args):
        sys.stderr.write("error: --digest-file requires a value\n")
        return EXIT_USAGE
    digest_file = args[position + 1]
    targets = [a for i, a in enumerate(args) if i not in (position, position + 1)]
    if not targets:
        sys.stderr.write("error: no target paths supplied\n")
        return EXIT_USAGE
    try:
        blocked = load_blocked_digests(digest_file)
    except GuardConfigError as exc:
        sys.stderr.write(f"error: {exc}\n")
        return EXIT_USAGE
    findings = scan_paths(targets, blocked)
    if not findings:
        sys.stdout.write("no leaks detected\n")
        return EXIT_CLEAN
    sys.stderr.write("commit aborted: blocked entity token detected\n")
    for finding in findings:
        sys.stderr.write(finding.render() + "\n")
    return EXIT_LEAK


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(run())
