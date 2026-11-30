#!/usr/bin/env python3
"""Compute a salted SHA-256 digest for a blocked entity name.

Run this locally to add a new entry to tools/entity_blocklist.json. The
plaintext name is read from stdin so it never lands in shell history or logs.
"""

from __future__ import annotations

import getpass
import hashlib
import os
import sys

DEFAULT_SALT_ENV = "ENTITY_LEAK_GUARD_SALT"
DEFAULT_SALT = "eneik-entity-leak-guard-v1"


def main() -> int:
    salt = os.environ.get(DEFAULT_SALT_ENV, DEFAULT_SALT)
    name = getpass.getpass("Blocked entity name (input hidden): ").strip().lower()
    if not name:
        print("empty name", file=sys.stderr)
        return 2
    digest = hashlib.sha256((salt + "\x00" + name).encode("utf-8")).hexdigest()
    print(digest)
    return 0


if __name__ == "__main__":
    sys.exit(main())
