#!/usr/bin/env python3
"""Blind leak guard: fails non-zero when a blocked hash token appears in scanned text.

Usage:
    python3 scripts/entity_leak_guard.py --blocked BLOCKED_HASHES.txt --scan build/test-logs

Exit codes:
    0  no blocked hash found
    1  at least one blocked hash found (hard blocking gate)
    2  usage or IO error
"""

import argparse
import hashlib
import os
import sys


def load_blocked(path):
    blocked = set()
    with open(path, "r", encoding="utf-8") as handle:
        for line in handle:
            token = line.strip()
            if token and not token.startswith("#"):
                blocked.add(token.lower())
    return blocked


def iter_files(root):
    if os.path.isfile(root):
        yield root
        return
    for dirpath, _dirnames, filenames in os.walk(root):
        for name in sorted(filenames):
            yield os.path.join(dirpath, name)


def scan(root, blocked):
    hits = []
    for path in iter_files(root):
        try:
            with open(path, "r", encoding="utf-8", errors="replace") as handle:
                text = handle.read()
        except OSError as exc:
            print("entity_leak_guard: cannot read %s: %s" % (path, exc), file=sys.stderr)
            return None
        lowered = text.lower()
        for token in blocked:
            if token in lowered:
                hits.append((path, token))
        digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
        if digest in blocked:
            hits.append((path, digest))
    return hits


def main(argv=None):
    parser = argparse.ArgumentParser(description="Blocked-hash leak guard")
    parser.add_argument("--blocked", required=True, help="file with one blocked hash token per line")
    parser.add_argument("--scan", required=True, help="file or directory to scan")
    args = parser.parse_args(argv)

    try:
        blocked = load_blocked(args.blocked)
    except OSError as exc:
        print("entity_leak_guard: cannot read blocked list: %s" % exc, file=sys.stderr)
        return 2

    if not blocked:
        print("entity_leak_guard: blocked list is empty; refusing to pass", file=sys.stderr)
        return 2

    hits = scan(args.scan, blocked)
    if hits is None:
        return 2
    if hits:
        for path, token in hits:
            print("entity_leak_guard: BLOCKED token %s found in %s" % (token, path), file=sys.stderr)
        return 1

    print("entity_leak_guard: OK (%d blocked tokens, no match)" % len(blocked))
    return 0


if __name__ == "__main__":
    sys.exit(main())
