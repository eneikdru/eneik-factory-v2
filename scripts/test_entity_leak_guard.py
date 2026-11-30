"""Tests for the blind SHA-256 leak guard.

These tests prove the acceptance criteria:
  * an injected blocked token makes the guard exit non-zero and report only
    path, line and hash prefix;
  * a clean tree exits zero and reports how many files and hashes were
    compared;
  * the guard's own source and stdout never contain a plaintext blocked name.
"""

from __future__ import annotations

import hashlib
import subprocess
import sys
from pathlib import Path

import pytest

SCRIPT_DIR = Path(__file__).resolve().parent
GUARD = SCRIPT_DIR / "entity_leak_guard.py"

BLOCKED_NAME = "super-secret-blocked-name"
BLOCKED_HASH = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


def _write_manifest(tmp_path: Path) -> Path:
    manifest = tmp_path / "blocked_hashes.txt"
    manifest.write_text(
        "# test manifest\n" + BLOCKED_HASH + "\n", encoding="utf-8"
    )
    return manifest


def _run_guard(root: Path, manifest: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(GUARD), "--root", str(root), "--manifest", str(manifest)],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_token_fails_and_reports_only_hash(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path)
    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    target = scan_root / "leaky.txt"
    target.write_text("prefix " + BLOCKED_NAME + " suffix\n", encoding="utf-8")

    result = _run_guard(scan_root, manifest)

    assert result.returncode == 1
    assert "leaky.txt" in result.stdout
    assert BLOCKED_HASH[:12] in result.stdout
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path)
    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    (scan_root / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

    result = _run_guard(scan_root, manifest)

    assert result.returncode == 0
    assert "1 file(s) scanned" in result.stdout
    assert "1 hash(es) compared" in result.stdout
    assert BLOCKED_NAME not in result.stdout


def test_guard_source_contains_no_plaintext_blocked_name() -> None:
    source = GUARD.read_text(encoding="utf-8")
    assert BLOCKED_NAME not in source


def test_missing_manifest_is_configuration_error(tmp_path: Path) -> None:
    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    result = _run_guard(scan_root, tmp_path / "does-not-exist.txt")
    assert result.returncode == 2


def test_invalid_manifest_digest_is_rejected(tmp_path: Path) -> None:
    manifest = tmp_path / "blocked_hashes.txt"
    manifest.write_text("not-a-valid-digest\n", encoding="utf-8")
    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    result = _run_guard(scan_root, manifest)
    assert result.returncode == 2
