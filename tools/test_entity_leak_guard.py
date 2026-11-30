#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard."""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402

SALT = "test-salt-fixed-seed"
BLOCKED_TOKEN = "ENT-042"


def _write_blocklist(tmp_path: Path, tokens) -> Path:
    path = tmp_path / "blocklist.json"
    payload = {
        "algorithm": "sha256",
        "digests": [guard.digest(SALT, t) for t in tokens],
    }
    path.write_text(json.dumps(payload), encoding="utf-8")
    return path


def test_digest_is_deterministic_and_case_insensitive():
    assert guard.digest(SALT, "ENT-042") == guard.digest(SALT, "ent-042")
    assert guard.digest(SALT, "ENT-042") != guard.digest("other-salt", "ENT-042")


def test_hit_reports_file_and_line_and_exits_nonzero(tmp_path, capsys):
    target = tmp_path / "leaky.txt"
    target.write_text("clean line\nthis has ENT-042 inside\n", encoding="utf-8")
    blocklist = _write_blocklist(tmp_path, [BLOCKED_TOKEN])

    code = guard.main([str(target), "--blocklist", str(blocklist), "--salt", SALT])
    captured = capsys.readouterr()

    assert code == 1
    assert f"{target}:2" in captured.err
    assert "FAILED" in captured.err


def test_clean_scan_exits_zero_and_prints_summary(tmp_path, capsys):
    target = tmp_path / "clean.txt"
    target.write_text("nothing to see here\n", encoding="utf-8")
    blocklist = _write_blocklist(tmp_path, [BLOCKED_TOKEN])

    code = guard.main([str(target), "--blocklist", str(blocklist), "--salt", SALT])
    captured = capsys.readouterr()

    assert code == 0
    assert "OK" in captured.out
    assert "scanned=1" in captured.out
    assert "hits=0" in captured.out


def test_missing_target_fails_loudly(tmp_path, capsys):
    blocklist = _write_blocklist(tmp_path, [BLOCKED_TOKEN])
    missing = tmp_path / "does-not-exist.txt"

    code = guard.main([str(missing), "--blocklist", str(blocklist), "--salt", SALT])
    captured = capsys.readouterr()

    assert code == 2
    assert "does not exist" in captured.err


def test_missing_salt_fails_loudly(tmp_path, monkeypatch, capsys):
    monkeypatch.delenv(guard.DEFAULT_SALT_ENV, raising=False)
    target = tmp_path / "clean.txt"
    target.write_text("clean\n", encoding="utf-8")
    blocklist = _write_blocklist(tmp_path, [BLOCKED_TOKEN])

    code = guard.main([str(target), "--blocklist", str(blocklist)])
    captured = capsys.readouterr()

    assert code == 2
    assert "salt is required" in captured.err


def test_guard_source_and_blocklist_contain_no_plaintext_blocked_names():
    """The guard must not itself become the leak."""
    repo_root = Path(__file__).resolve().parent.parent
    guard_source = (repo_root / "tools" / "entity_leak_guard.py").read_text(encoding="utf-8")
    blocklist_text = (repo_root / "tools" / "entity_leak_blocklist.json").read_text(encoding="utf-8")

    # The shipped blocklist must be digest-only: no plaintext ENT-### tokens.
    import re

    ent_pattern = re.compile(r"ENT-\d{3}")
    assert not ent_pattern.search(blocklist_text), "blocklist must not contain plaintext entity names"
    # The guard source must not hardcode any entity identifier either.
    assert not ent_pattern.search(guard_source), "guard source must not contain plaintext entity names"


def test_cli_end_to_end_via_subprocess(tmp_path):
    target = tmp_path / "leaky.txt"
    target.write_text("prefix ENT-042 suffix\n", encoding="utf-8")
    blocklist = _write_blocklist(tmp_path, [BLOCKED_TOKEN])
    script = Path(__file__).resolve().parent / "entity_leak_guard.py"

    proc = subprocess.run(
        [sys.executable, str(script), str(target), "--blocklist", str(blocklist), "--salt", SALT],
        capture_output=True,
        text=True,
    )

    assert proc.returncode == 1
    assert f"{target}:1" in proc.stderr
