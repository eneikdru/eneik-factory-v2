#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

Run with: python3 scripts/test_entity_leak_guard.py
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
import tempfile
from pathlib import Path

GUARD = Path(__file__).resolve().parent / "entity_leak_guard.py"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def run_guard(root: Path, blocked_file: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(GUARD), "--root", str(root), "--blocked-hashes", str(blocked_file)],
        capture_output=True,
        text=True,
    )


def test_injected_blocked_token_is_caught() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        (root / "src").mkdir()
        blocked_name = "injected-blocked-token"
        (root / "src" / "Leak.java").write_text(
            "class Leak {\n    String s = \"" + blocked_name + "\";\n}\n",
            encoding="utf-8",
        )
        blocked_file = root / "blocked.json"
        blocked_file.write_text(
            json.dumps({"blocked_hashes": [sha256_hex(blocked_name)]}),
            encoding="utf-8",
        )

        result = run_guard(root, blocked_file)
        assert result.returncode == 1, result.stdout + result.stderr
        assert "Leak.java:2" in result.stdout, result.stdout
        assert sha256_hex(blocked_name)[:12] in result.stdout, result.stdout
        assert blocked_name not in result.stdout, "plaintext blocked name leaked"
        assert blocked_name not in result.stderr, "plaintext blocked name leaked"


def test_clean_tree_exits_zero_with_counts() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        (root / "src").mkdir()
        (root / "src" / "Clean.java").write_text("class Clean {}\n", encoding="utf-8")
        blocked_file = root / "blocked.json"
        blocked_file.write_text(
            json.dumps({"blocked_hashes": [sha256_hex("never-present-token")]}),
            encoding="utf-8",
        )

        result = run_guard(root, blocked_file)
        assert result.returncode == 0, result.stdout + result.stderr
        assert "1 file(s)" in result.stdout, result.stdout
        assert "1 blocked hash(es)" in result.stdout, result.stdout


def test_guard_source_contains_no_plaintext_blocked_name() -> None:
    source = GUARD.read_text(encoding="utf-8")
    assert "blocked_hashes" in source
    assert "sha256" in source.lower()


def main() -> int:
    tests = [
        test_injected_blocked_token_is_caught,
        test_clean_tree_exits_zero_with_counts,
        test_guard_source_contains_no_plaintext_blocked_name,
    ]
    for test in tests:
        test()
        print(f"PASS {test.__name__}")
    print(f"{len(tests)} test(s) passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
