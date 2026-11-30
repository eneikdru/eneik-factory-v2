"""Falsification tests for the blind SHA-256 entity leak guard.

Each test proves one acceptance criterion. The tests never contain a
plaintext blocked name: they compute the SHA-256 of a synthetic token at
runtime and inject that digest into the blocklist.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402


SYNTHETIC_TOKEN = "ZzyzxSyntheticBlockedToken"
SYNTHETIC_DIGEST = hashlib.sha256(SYNTHETIC_TOKEN.encode("utf-8")).hexdigest()


def _write_blocklist(tmp_path: Path, digests: list[str]) -> Path:
    path = tmp_path / "blocklist.json"
    path.write_text(json.dumps({"hashes": digests}), encoding="utf-8")
    return path


def test_injected_token_is_detected_and_reports_only_hash_prefix(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_DIGEST])
    target = tmp_path / "leak.py"
    target.write_text(f"value = '{SYNTHETIC_TOKEN}'\n", encoding="utf-8")

    blocked = guard.load_blocklist(blocklist)
    report = guard.scan(tmp_path, blocked)

    assert not report.clean
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path.endswith("leak.py")
    assert match.line == 1
    assert match.hash_prefix == SYNTHETIC_DIGEST[: guard.HASH_PREFIX_LEN]
    rendered = report.render()
    assert SYNTHETIC_TOKEN not in rendered
    assert SYNTHETIC_DIGEST[: guard.HASH_PREFIX_LEN] in rendered


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_DIGEST])
    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    blocked = guard.load_blocklist(blocklist)
    report = guard.scan(tmp_path, blocked)

    assert report.clean
    assert report.files_scanned >= 1
    assert report.hashes_compared >= 1
    rendered = report.render()
    assert "files scanned:" in rendered
    assert "hashes compared:" in rendered


def test_cli_exits_non_zero_on_match(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_DIGEST])
    (tmp_path / "leak.py").write_text(f"x = '{SYNTHETIC_TOKEN}'\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(Path(guard.__file__)), "--root", str(tmp_path), "--blocklist", str(blocklist)],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 1
    assert SYNTHETIC_TOKEN not in result.stdout
    assert SYNTHETIC_TOKEN not in result.stderr
    assert SYNTHETIC_DIGEST[: guard.HASH_PREFIX_LEN] in result.stdout


def test_cli_exits_zero_on_clean_tree(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_DIGEST])
    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(Path(guard.__file__)), "--root", str(tmp_path), "--blocklist", str(blocklist)],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0
    assert "files scanned:" in result.stdout
    assert "hashes compared:" in result.stdout


def test_all_surfaces_use_the_same_implementation(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_DIGEST])
    (tmp_path / "prompts").mkdir()
    (tmp_path / "prompts" / "p.txt").write_text(f"{SYNTHETIC_TOKEN}\n", encoding="utf-8")
    (tmp_path / "logs").mkdir()
    (tmp_path / "logs" / "run.log").write_text(f"{SYNTHETIC_TOKEN}\n", encoding="utf-8")
    (tmp_path / "context").mkdir()
    (tmp_path / "context" / "bundle.json").write_text(json.dumps({"k": SYNTHETIC_TOKEN}), encoding="utf-8")
    (tmp_path / "code.py").write_text(f"{SYNTHETIC_TOKEN}\n", encoding="utf-8")

    blocked = guard.load_blocklist(blocklist)
    report = guard.scan(tmp_path, blocked)

    matched_paths = {Path(m.path).name for m in report.matches}
    assert {"p.txt", "run.log", "bundle.json", "code.py"} <= matched_paths


def test_blocklist_rejects_plaintext_entries(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_TOKEN])
    with pytest.raises(guard.BlocklistError):
        guard.load_blocklist(blocklist)


def test_self_audit_scans_guard_source(tmp_path: Path) -> None:
    blocklist = _write_blocklist(tmp_path, [SYNTHETIC_DIGEST])
    blocked = guard.load_blocklist(blocklist)
    matches = guard._self_audit(blocked)
    assert matches == []
