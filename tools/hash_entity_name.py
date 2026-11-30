#!/usr/bin/env python3
"""Compute the SHA-256 digest of an entity name for the leak blocklist.

Reads the name from stdin so it never lands in shell history or process
arguments. Prints only the digest.
"""

from __future__ import annotations

import hashlib
import sys


def main() -> int:
    name = sys.stdin.readline().rstrip("\n")
    if not name:
        print("hash_entity_name: empty input", file=sys.stderr)
        return 2
    print(hashlib.sha256(name.encode("utf-8")).hexdigest())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
