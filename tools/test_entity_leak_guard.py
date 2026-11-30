#!/usr/bin/env python3
"""Tests for the blind SHA-256 leak guard.

Run with:  python3 -m pytest tools/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import subprocess
import sys
from pathlib import Path

import pytest

TOOLS = Path(__file__).resolve().parent
GUARD = TOOLS / "entity_leak_guard.py"

SALT_HEX = "9f2c4a7e1b3d5068"
BLOCKED_TOKEN = "blocked_entity_alpha"


def _digest(salt_hex: str, token: str) -> str:
    salt = bytes.fromhex(salt_hex)
    return hashlib.sha256(salt + token.encode("utf-8")).hexdigest()


def _write_blocklist(path: Path, tokens: list[str]) -> Path:
    lines = [f"{SALT_HEX}:{_digest(SALT_HEX, t)}" for t in tokens]
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return path


def _run(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(GUARD), *args],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_token_reports_file_and_line(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path / "blocklist.txt", [BLOCKED_TOKEN])
    target = tmp_path / "target.txt"
    target.write_text(f"clean line\n{BLOCKED_TOKEN} here\n", encoding="utf-8")

    result = _run("--target", str(target), "--blocklist", str(blocklist))

    assert result.returncode == 1
    assert f"{target}:2" in result.stdout


def test_clean_repository_exits_zero_with_summary(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path / "blocklist.txt", [BLOCKED_TOKEN])
    target = tmp_path / "clean.txt"
    target.write_text("nothing to see here\n", encoding="utf-8")

    result = _run("--target", str(target), "--blocklist", str(blocklist))

    assert result.returncode == 0
    assert "clean" in result.stdout
    assert "scanned 1 artifact" in result.stdout


def test_blocklist_contains_no_plaintext(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path / "blocklist.txt", [BLOCKED_TOKEN])
    content = blocklist.read_text(encoding="utf-8")
    assert BLOCKED_TOKEN not in content
    assert _digest(SALT_HEX, BLOCKED_TOKEN) in content


def test_missing_target_fails_loudly(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path / "blocklist.txt", [BLOCKED_TOKEN])
    missing = tmp_path / "does-not-exist"

    result = _run("--target", str(missing), "--blocklist", str(blocklist))

    assert result.returncode == 2
    assert "does not exist" in result.stderr


def test_malformed_blocklist_is_configuration_error(tmp_path: Path) -> None:
    blocklist = tmp_path / "blocklist.txt"
    blocklist.write_text("not-a-valid-entry\n", encoding="utf-8")
    target = tmp_path / "clean.txt"
    target.write_text("clean\n", encoding="utf-8")

    result = _run("--target", str(target), "--blocklist", str(blocklist))

    assert result.returncode == 2
    assert "configuration error" in result.stderr
