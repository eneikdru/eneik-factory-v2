#!/usr/bin/env python3
"""Print the SHA-256 hex digest of a blocked name for the leak-guard registry.

This helper is the only place an operator ever types a plaintext name. It
prints the digest to stdout and nothing else, so the plaintext never reaches
a file, a log or a commit (BARCAN-TAG-07: no plaintext secrets in artefacts).

Usage:
    python3 scripts/hash_entity_name.py "Some Name"
    python3 scripts/hash_entity_name.py --stdin < names.txt
"""

from __future__ import annotations

import argparse
import hashlib
import sys
from typing import List, Optional, Sequence


def sha256_hex(value: str) -> str:
    """Return the lowercase hex SHA-256 digest of a UTF-8 string."""

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Hash a blocked name for docs/factory-2.0/blocked_hashes.json."
    )
    parser.add_argument(
        "names",
        nargs="*",
        help="name(s) to hash; omit and use --stdin to read one per line",
    )
    parser.add_argument(
        "--stdin",
        action="store_true",
        help="read names from stdin, one per line",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_parser().parse_args(argv)

    names: List[str] = list(args.names)
    if args.stdin:
        names.extend(line.rstrip("\n") for line in sys.stdin)

    names = [name for name in names if name]
    if not names:
        print("hash_entity_name: no names supplied", file=sys.stderr)
        return 2

    for name in names:
        print(sha256_hex(name))
    return 0


if __name__ == "__main__":
    sys.exit(main())
