import hashlib
import subprocess
import sys
from pathlib import Path

import pytest

TOOLS = Path(__file__).resolve().parents[1]
GUARD = TOOLS / "entity_leak_guard.py"
TEST_SALT = "test-salt-fixed-seed"


def digest(token: str) -> str:
    return hashlib.sha256(TEST_SALT.encode() + token.lower().encode()).hexdigest()


def run_guard(*args: str, salt: str | None = TEST_SALT) -> subprocess.CompletedProcess:
    env = {}
    if salt is not None:
        env["ENTITY_LEAK_GUARD_SALT"] = salt
    return subprocess.run(
        [sys.executable, str(GUARD), *args],
        capture_output=True,
        text=True,
        env={**__import__("os").environ, **env},
    )


def write_blocklist(tmp_path: Path, tokens: list[str]) -> Path:
    path = tmp_path / "blocklist.sha256"
    path.write_text("\n".join(digest(t) for t in tokens) + "\n", encoding="utf-8")
    return path


def test_detects_injected_token_and_reports_line(tmp_path: Path) -> None:
    blocklist = write_blocklist(tmp_path, ["blockedentity"])
    target = tmp_path / "sample.py"
    target.write_text("clean line\nblockedentity here\n", encoding="utf-8")
    result = run_guard(str(target), "--blocklist", str(blocklist))
    assert result.returncode == 1
    assert f"{target}:2" in result.stderr
    assert "blockedentity" not in result.stderr


def test_clean_scan_exits_zero_with_summary(tmp_path: Path) -> None:
    blocklist = write_blocklist(tmp_path, ["blockedentity"])
    target = tmp_path / "sample.py"
    target.write_text("nothing to see\n", encoding="utf-8")
    result = run_guard(str(target), "--blocklist", str(blocklist))
    assert result.returncode == 0
    assert "scanned 1 artifact" in result.stdout


def test_missing_target_fails_loudly(tmp_path: Path) -> None:
    blocklist = write_blocklist(tmp_path, ["blockedentity"])
    result = run_guard(str(tmp_path / "does-not-exist"), "--blocklist", str(blocklist))
    assert result.returncode == 2
    assert "does not exist" in result.stderr


def test_missing_salt_fails_loudly(tmp_path: Path) -> None:
    blocklist = write_blocklist(tmp_path, ["blockedentity"])
    target = tmp_path / "sample.py"
    target.write_text("clean\n", encoding="utf-8")
    result = run_guard(str(target), "--blocklist", str(blocklist), salt=None)
    assert result.returncode == 2
    assert "missing salt" in result.stderr


def test_guard_source_contains_no_plaintext_blocked_names() -> None:
    source = GUARD.read_text(encoding="utf-8")
    blocklist = (TOOLS / "entity_blocklist.sha256").read_text(encoding="utf-8")
    for token in ("blockedentity",):
        assert token not in source
        assert token not in blocklist
