#!/usr/bin/env python3
"""Generate salted SHA-256 digests for the blind leak guard blocklist.

Reads entity names from argv (or stdin, one per line) and prints digests that
can be pasted into tools/entity_leak_blocklist.txt. Plaintext names are never
written to disk by this tool.

Usage:
    python3 tools/entity_leak_digest.py NAME [NAME ...]
    printf 'NAME\n' | python3 tools/entity_leak_digest.py
"""

from __future__ import annotations

import sys
from typing import Iterable, List

from entity_leak_guard import digest_token, resolve_salt, DEFAULT_SALT_ENV


def collect(argv: List[str]) -> List[str]:
    if argv:
        return argv
    return [line.strip() for line in sys.stdin if line.strip()]


def main(argv: Iterable[str] | None = None) -> int:
    names = collect(list(sys.argv[1:] if argv is None else argv))
    if not names:
        print("error: no entity names supplied", file=sys.stderr)
        return 2

    salt = resolve_salt(DEFAULT_SALT_ENV)
    for name in names:
        print(digest_token(name, salt))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
