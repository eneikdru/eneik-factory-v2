#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

Run with: python -m pytest tools/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest

TOOLS = Path(__file__).resolve().parent
GUARD = TOOLS / "entity_leak_guard.py"
SALT = "test-salt-fixed-seed"
BLOCKED = "BlockedEntityName"


def _digest(name: str, salt: str = SALT) -> str:
    import hashlib

    return hashlib.sha256((salt + name).encode("utf-8")).hexdigest()


def _write_blocklist(tmp_path: Path, names: list[str]) -> Path:
    path = tmp_path / "blocklist.json"
    path.write_text(
        json.dumps({"digests": [_digest(n) for n in names]}), encoding="utf-8"
    )
    return path


def _run(args: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(GUARD), *args],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_token_reports_file_and_line_and_fails(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [BLOCKED])
    target = tmp_path / "artifact.txt"
    target.write_text(f"clean line\nvalue = {BLOCKED}\n", encoding="utf-8")

    result = _run([str(target), "--blocklist", str(blocklist), "--salt", SALT])

    assert result.returncode == 1
    assert f"{target}:2" in result.stdout
    assert BLOCKED not in result.stdout
    assert BLOCKED not in result.stderr


def test_clean_repository_state_exits_zero_with_summary(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [BLOCKED])
    target = tmp_path / "artifact.txt"
    target.write_text("nothing to see here\n", encoding="utf-8")

    result = _run([str(target), "--blocklist", str(blocklist), "--salt", SALT])

    assert result.returncode == 0
    assert "scanned 1 artifact(s)" in result.stdout
    assert "0 leaks" in result.stdout


def test_guard_source_and_blocklist_contain_no_plaintext() -> None:
    blocklist = TOOLS / "entity_leak_blocklist.json"
    payload = json.loads(blocklist.read_text(encoding="utf-8"))
    for entry in payload["digests"]:
        assert len(entry) == 64
        assert all(c in "0123456789abcdef" for c in entry)

    for source in (GUARD, TOOLS / "hash_entity_name.py"):
        text = source.read_text(encoding="utf-8")
        assert BLOCKED not in text


def test_missing_target_fails_loudly(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [BLOCKED])
    missing = tmp_path / "does-not-exist"

    result = _run([str(missing), "--blocklist", str(blocklist), "--salt", SALT])

    assert result.returncode == 2
    assert "does not exist" in result.stderr


def test_missing_salt_fails_loudly(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    blocklist = _write_blocklist(tmp_path, [BLOCKED])
    target = tmp_path / "artifact.txt"
    target.write_text("clean\n", encoding="utf-8")
    monkeypatch.delenv("ENTITY_LEAK_GUARD_SALT", raising=False)

    result = _run([str(target), "--blocklist", str(blocklist)])

    assert result.returncode == 2
    assert "salt is required" in result.stderr


def test_plaintext_blocklist_entry_is_rejected(tmp_path: Path) -> None:
    blocklist = tmp_path / "blocklist.json"
    blocklist.write_text(json.dumps({"digests": [BLOCKED]}), encoding="utf-8")
    target = tmp_path / "artifact.txt"
    target.write_text("clean\n", encoding="utf-8")

    result = _run([str(target), "--blocklist", str(blocklist), "--salt", SALT])

    assert result.returncode == 2
    assert "plaintext forbidden" in result.stderr
