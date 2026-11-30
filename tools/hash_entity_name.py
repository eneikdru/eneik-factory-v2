#!/usr/bin/env python3
"""Compute a salted SHA-256 digest for a blocked name, without storing it.

Usage:
  ENTITY_LEAK_GUARD_SALT=... python tools/hash_entity_name.py "Some Name"

The plaintext is read from argv, hashed, and never written anywhere. The
resulting digest is what belongs in tools/entity_leak_blocklist.json.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Hash a blocked name into a salted digest.")
    parser.add_argument("name", help="Plaintext name to hash (not persisted).")
    parser.add_argument("--salt", default=None, help=f"Salt (defaults to ${DEFAULT_SALT_ENV}).")
    args = parser.parse_args(argv)

    salt = args.salt if args.salt is not None else os.environ.get(DEFAULT_SALT_ENV)
    if not salt:
        print(f"hash_entity_name: error: salt required via --salt or {DEFAULT_SALT_ENV}", file=sys.stderr)
        return 2

    digest = hashlib.sha256((salt + args.name).encode("utf-8")).hexdigest()
    print(digest)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
