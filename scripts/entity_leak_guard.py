#!/usr/bin/env python3
"""Blocked-hash-token leak guard.

Scans tracked files for SHA-256 hashes of blocked tokens. Exits non-zero when any
blocked token hash is found, so it can be wired as a hard blocking gate.
"""

import argparse
import hashlib
import os
import sys

BLOCKED_TOKENS = [
    "BLOCKED_LEAK_TOKEN",
    "factory-internal-secret",
]

SKIP_DIRS = {".git", "node_modules", "target", "build", ".eneik"}


def blocked_hashes():
    return {hashlib.sha256(t.encode("utf-8")).hexdigest() for t in BLOCKED_TOKENS}


def iter_files(root):
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            yield os.path.join(dirpath, name)


def scan(root):
    hashes = blocked_hashes()
    findings = []
    for path in iter_files(root):
        try:
            with open(path, "rb") as handle:
                data = handle.read()
        except OSError:
            continue
        digest = hashlib.sha256(data).hexdigest()
        if digest in hashes:
            findings.append(path)
    return findings


def main(argv=None):
    parser = argparse.ArgumentParser(description="Blocked-hash-token leak guard")
    parser.add_argument("--root", default=".", help="repository root to scan")
    args = parser.parse_args(argv)

    findings = scan(args.root)
    if findings:
        for path in findings:
            print("LEAK_GUARD_BLOCKED: " + path, file=sys.stderr)
        return 1
    print("LEAK_GUARD_OK: no blocked hash tokens found")
    return 0


if __name__ == "__main__":
    sys.exit(main())
