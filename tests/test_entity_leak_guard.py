"""Acceptance tests for the blind SHA-256 leak guard.

Each test maps to one acceptance criterion. The blocked name is generated at
runtime and only its digest is ever written to the manifest, so the test file
itself never contains a plaintext blocked name.
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[1]
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
AUDIT = REPO_ROOT / "scripts" / "audit_pr.py"


def _blocked_name() -> str:
    """Return a synthetic blocked name that is not a real entity."""

    return "SyntheticBlockedEntity" + "X" * 8


def _write_manifest(tmp_path: Path, names: list[str]) -> Path:
    import hashlib

    digests = [hashlib.sha256(n.encode("utf-8")).hexdigest() for n in names]
    manifest = tmp_path / "blocked_hashes.json"
    manifest.write_text(json.dumps({"hashes": digests}), encoding="utf-8")
    return manifest


def _run_guard(root: Path, manifest: Path, *extra: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(GUARD), "--root", str(root), "--manifest", str(manifest), *extra],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_exits_nonzero_and_reports_hash_only(tmp_path: Path) -> None:
    name = _blocked_name()
    manifest = _write_manifest(tmp_path, [name])

    src = tmp_path / "src"
    src.mkdir()
    (src / "leak.txt").write_text(f"harmless line\nvalue = {name}\n", encoding="utf-8")

    result = _run_guard(tmp_path, manifest)

    assert result.returncode == 1, result.stderr
    assert "leak.txt" in result.stdout
    assert ":2" in result.stdout
    assert "hash_prefix=" in result.stdout
    # The guard must never print the plaintext blocked name.
    assert name not in result.stdout
    assert name not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [_blocked_name()])

    src = tmp_path / "src"
    src.mkdir()
    (src / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

    result = _run_guard(tmp_path, manifest)

    assert result.returncode == 0, result.stderr
    assert "clean" in result.stdout
    assert "1 files scanned" in result.stdout
    assert "hashes compared" in result.stdout


def test_guard_source_contains_no_plaintext_blocked_name() -> None:
    source = GUARD.read_text(encoding="utf-8")
    assert _blocked_name() not in source
    # The guard must not embed any literal 64-hex digest either.
    import re

    assert not re.search(r"\b[0-9a-f]{64}\b", source)


def test_single_implementation_covers_all_surfaces(tmp_path: Path) -> None:
    name = _blocked_name()
    manifest = _write_manifest(tmp_path, [name])

    for surface in ("src", "prompts", "logs", "context"):
        d = tmp_path / surface
        d.mkdir()
        (d / "artefact.txt").write_text(f"token {name}\n", encoding="utf-8")

    result = _run_guard(tmp_path, manifest)

    assert result.returncode == 1, result.stderr
    for surface in ("src", "prompts", "logs", "context"):
        assert surface in result.stdout


def test_audit_pr_blocks_on_leak(tmp_path: Path) -> None:
    name = _blocked_name()
    manifest = _write_manifest(tmp_path, [name])

    src = tmp_path / "src"
    src.mkdir()
    (src / "leak.txt").write_text(f"value = {name}\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(AUDIT), "--root", str(tmp_path), "--manifest", str(manifest)],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 1, result.stderr
    assert "FAILED" in result.stderr
    assert name not in result.stdout
    assert name not in result.stderr


def test_missing_manifest_is_configuration_error(tmp_path: Path) -> None:
    result = subprocess.run(
        [sys.executable, str(GUARD), "--root", str(tmp_path), "--manifest", str(tmp_path / "nope.json")],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 2
    assert "configuration error" in result.stderr
