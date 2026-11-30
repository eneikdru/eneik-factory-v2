#!/usr/bin/env python3
"""Blind SHA-256 leak guard.

Compares SHA-256 digests of blocked entity names against every scanned
artefact. The guard never holds, prints or logs a plaintext blocked name:
the blocklist file stores digests only, and all reporting is limited to
file path, line number and a short hash prefix.

Exit codes:
    0 - clean tree, no blocked digest found
    1 - at least one blocked digest found (hard blocking gate)
    2 - configuration or usage error
"""

import argparse
import hashlib
import json
import os
import sys
from pathlib import Path

DEFAULT_BLOCKLIST = Path("tools/entity_leak_blocklist.json")
DEFAULT_ROOTS = ("src", "docs", "tools", "scripts")
DEFAULT_EXCLUDES = (
    ".git",
    ".eneik",
    "node_modules",
    "target",
    "build",
    "dist",
    ".venv",
    "__pycache__",
)
HASH_PREFIX_LEN = 12
MAX_FILE_BYTES = 8 * 1024 * 1024


def sha256_hex(text):
    """Return the lowercase hex SHA-256 digest of a UTF-8 string."""
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_blocked_hashes(blocklist_path):
    """Load blocked digests from the blocklist file.

    Accepts either a JSON list of hex digests or an object with a
    ``blocked_hashes`` list. Plaintext names are rejected outright so the
    blocklist can never become a secret-bearing artefact.
    """
    path = Path(blocklist_path)
    if not path.is_file():
        raise SystemExit(
            "entity_leak_guard: blocklist not found: %s" % path
        )
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise SystemExit(
            "entity_leak_guard: cannot parse blocklist %s: %s" % (path, exc)
        )

    if isinstance(raw, dict):
        entries = raw.get("blocked_hashes", [])
    elif isinstance(raw, list):
        entries = raw
    else:
        raise SystemExit(
            "entity_leak_guard: blocklist must be a list or an object "
            "with a blocked_hashes list"
        )

    blocked = set()
    for entry in entries:
        if not isinstance(entry, str):
            raise SystemExit(
                "entity_leak_guard: blocklist entries must be hex digests"
            )
        candidate = entry.strip().lower()
        if len(candidate) != 64 or any(
            ch not in "0123456789abcdef" for ch in candidate
        ):
            raise SystemExit(
                "entity_leak_guard: blocklist entry is not a SHA-256 hex "
                "digest; plaintext names are not permitted in the blocklist"
            )
        blocked.add(candidate)
    return blocked


def iter_files(roots, excludes):
    """Yield every regular file under the given roots, skipping excludes."""
    for root in roots:
        root_path = Path(root)
        if not root_path.exists():
            continue
        if root_path.is_file():
            yield root_path
            continue
        for dirpath, dirnames, filenames in os.walk(root_path):
            dirnames[:] = [
                d for d in dirnames if d not in excludes
            ]
            for name in filenames:
                candidate = Path(dirpath) / name
                if any(part in excludes for part in candidate.parts):
                    continue
                yield candidate


def scan_file(path, blocked_hashes):
    """Scan one file for blocked digests.

    Returns a list of (path, line_number, hash_prefix) tuples. Only the
    digest prefix is reported, never the matched text.
    """
    findings = []
    try:
        if path.stat().st_size > MAX_FILE_BYTES:
            return findings
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return findings

    for line_number, line in enumerate(text.splitlines(), start=1):
        stripped = line.strip()
        if not stripped:
            continue
        digest = sha256_hex(stripped)
        if digest in blocked_hashes:
            findings.append(
                (str(path), line_number, digest[:HASH_PREFIX_LEN])
            )
            continue
        for token in stripped.replace("\t", " ").split(" "):
            token = token.strip("\"',;:()[]{}")
            if not token:
                continue
            token_digest = sha256_hex(token)
            if token_digest in blocked_hashes:
                findings.append(
                    (str(path), line_number, token_digest[:HASH_PREFIX_LEN])
                )
                break
    return findings


def run_scan(roots, excludes, blocked_hashes):
    """Scan all roots and return (findings, files_scanned)."""
    findings = []
    files_scanned = 0
    for path in iter_files(roots, excludes):
        files_scanned += 1
        findings.extend(scan_file(path, blocked_hashes))
    return findings, files_scanned


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Blind SHA-256 leak guard (digest-only reporting)."
    )
    parser.add_argument(
        "--blocklist",
        default=str(DEFAULT_BLOCKLIST),
        help="path to the digest-only blocklist JSON",
    )
    parser.add_argument(
        "--root",
        action="append",
        dest="roots",
        help="root directory or file to scan (repeatable)",
    )
    parser.add_argument(
        "--exclude",
        action="append",
        dest="excludes",
        help="directory name to exclude (repeatable)",
    )
    args = parser.parse_args(argv)

    roots = tuple(args.roots) if args.roots else DEFAULT_ROOTS
    excludes = set(DEFAULT_EXCLUDES)
    if args.excludes:
        excludes.update(args.excludes)

    blocked_hashes = load_blocked_hashes(args.blocklist)
    findings, files_scanned = run_scan(roots, excludes, blocked_hashes)

    for path, line_number, hash_prefix in findings:
        print(
            "LEAK %s:%d hash_prefix=%s"
            % (path, line_number, hash_prefix)
        )

    print(
        "entity_leak_guard: scanned %d files, compared %d blocked hashes, "
        "%d finding(s)"
        % (files_scanned, len(blocked_hashes), len(findings))
    )

    if findings:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
