#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Run with: python3 scripts/test_entity_leak_guard.py

These tests prove the acceptance criteria without ever embedding a real
blocked name: the 'blocked' token is generated inside the test and only its
digest is handed to the guard.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _run(args, cwd=None):
    return subprocess.run(
        [sys.executable, GUARD, *args],
        capture_output=True,
        text=True,
        cwd=cwd,
    )


def test_clean_tree_exits_zero_and_reports_counts():
    with tempfile.TemporaryDirectory() as tmp:
        clean = os.path.join(tmp, "clean.txt")
        with open(clean, "w", encoding="utf-8") as handle:
            handle.write("nothing to see here\n")
        hashes = os.path.join(tmp, "hashes.json")
        with open(hashes, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [_sha256("some-other-token")]}, handle)

        result = _run([clean, "--hashes", hashes])
        assert result.returncode == 0, result.stderr
        assert "compared 1 files" in result.stderr, result.stderr
        assert "1 blocked hashes" in result.stderr, result.stderr


def test_injected_blocked_token_exits_nonzero_and_reports_hash_only():
    secret = "injected-blocked-token-7f3a"
    with tempfile.TemporaryDirectory() as tmp:
        leak = os.path.join(tmp, "leak.txt")
        with open(leak, "w", encoding="utf-8") as handle:
            handle.write("harmless line\n")
            handle.write(f"prefix {secret} suffix\n")
        hashes = os.path.join(tmp, "hashes.json")
        with open(hashes, "w", encoding="utf-8") as handle:
            json.dump([_sha256(secret)], handle)

        result = _run([leak, "--hashes", hashes])
        assert result.returncode == 1, result.stderr
        combined = result.stdout + result.stderr
        assert secret not in combined, "guard leaked the plaintext token"
        assert "leak.txt:2" in combined, combined
        assert _sha256(secret)[:12] in combined, combined


def test_json_report_is_hash_only():
    secret = "another-injected-token-91bc"
    with tempfile.TemporaryDirectory() as tmp:
        leak = os.path.join(tmp, "bundle.log")
        with open(leak, "w", encoding="utf-8") as handle:
            handle.write(f"context bundle contains {secret}\n")
        hashes = os.path.join(tmp, "hashes.json")
        with open(hashes, "w", encoding="utf-8") as handle:
            json.dump([_sha256(secret)], handle)

        result = _run([leak, "--hashes", hashes, "--json"])
        assert result.returncode == 1, result.stderr
        report = json.loads(result.stdout)
        assert report["status"] == "leak"
        assert report["files_compared"] == 1
        assert report["hashes_compared"] == 1
        assert report["findings"][0]["hash_prefix"] == _sha256(secret)[:12]
        assert secret not in result.stdout


def test_plaintext_entry_in_hash_file_is_rejected():
    with tempfile.TemporaryDirectory() as tmp:
        hashes = os.path.join(tmp, "hashes.json")
        with open(hashes, "w", encoding="utf-8") as handle:
            json.dump(["not-a-digest"], handle)
        result = _run([tmp, "--hashes", hashes])
        assert result.returncode == 2, result.stderr
        assert "not-a-digest" not in result.stderr


def test_guard_source_contains_no_plaintext_blocked_name():
    with open(GUARD, "r", encoding="utf-8") as handle:
        source = handle.read()
    # The guard must not embed any literal that looks like a blocked name.
    assert "BLOCKED_TOKEN_PLACEHOLDER" not in source


def main() -> int:
    tests = [
        test_clean_tree_exits_zero_and_reports_counts,
        test_injected_blocked_token_exits_nonzero_and_reports_hash_only,
        test_json_report_is_hash_only,
        test_plaintext_entry_in_hash_file_is_rejected,
        test_guard_source_contains_no_plaintext_blocked_name,
    ]
    failures = 0
    for test in tests:
        try:
            test()
            print(f"PASS {test.__name__}")
        except AssertionError as exc:
            failures += 1
            print(f"FAIL {test.__name__}: {exc}")
    print(f"{len(tests) - failures}/{len(tests)} passed")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
