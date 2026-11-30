#!/usr/bin/env python3
"""Blind SHA-256 leak guard scanner.

Compares SHA-256 hashes of blocked names against every scanned artefact so a
leak is detected without the guard ever holding or printing a real name.

The same single implementation covers all scan surfaces (code, prompts, logs
and context bundles); there is no per-surface copy.
"""

import hashlib
import json
import os
import sys

BLOCKED_HASHES_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs",
    "factory-2.0",
    "blocked_hashes.json",
)

# Surfaces covered by the single scanner implementation.
SCAN_SURFACES = ("code", "prompts", "logs", "context")

# Directories that are never scanned (build output, VCS metadata, deps).
SKIP_DIRS = {".git", "node_modules", "target", "build", "dist", ".eneik"}

HASH_PREFIX_LEN = 12


def load_blocked_hashes(path=BLOCKED_HASHES_PATH):
    """Load the set of blocked SHA-256 hex digests. Never returns plaintext."""
    with open(path, "r", encoding="utf-8") as handle:
        data = json.load(handle)
    if isinstance(data, dict):
        entries = data.get("hashes", [])
    else:
        entries = data
    return {str(entry).strip().lower() for entry in entries if str(entry).strip()}


def iter_files(root):
    """Yield every scannable file path under root, skipping build/VCS dirs."""
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            yield os.path.join(dirpath, name)


def scan_file(path, blocked_hashes):
    """Return list of (line_number, hash_prefix) matches for one file."""
    matches = []
    try:
        with open(path, "r", encoding="utf-8", errors="ignore") as handle:
            for line_number, line in enumerate(handle, start=1):
                for token in line.split():
                    digest = hashlib.sha256(token.encode("utf-8")).hexdigest()
                    if digest in blocked_hashes:
                        matches.append((line_number, digest[:HASH_PREFIX_LEN]))
    except (OSError, UnicodeError):
        return matches
    return matches


def scan(root, blocked_hashes):
    """Scan all surfaces under root. Returns (findings, files_scanned)."""
    findings = []
    files_scanned = 0
    for path in iter_files(root):
        files_scanned += 1
        for line_number, hash_prefix in scan_file(path, blocked_hashes):
            findings.append((path, line_number, hash_prefix))
    return findings, files_scanned


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    root = argv[0] if argv else os.getcwd()
    blocked_hashes = load_blocked_hashes()
    findings, files_scanned = scan(root, blocked_hashes)

    for path, line_number, hash_prefix in findings:
        # Report only path, line number and hash prefix - never plaintext.
        print(f"LEAK {path}:{line_number} sha256:{hash_prefix}")

    if findings:
        print(
            f"FAIL: {len(findings)} blocked hash match(es) across "
            f"{files_scanned} file(s) compared against {len(blocked_hashes)} hash(es)."
        )
        return 1

    print(
        f"OK: {files_scanned} file(s) compared against "
        f"{len(blocked_hashes)} blocked hash(es); no leaks found."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
