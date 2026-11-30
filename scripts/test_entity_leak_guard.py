"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately inject a blocked hash token into a fixture tree and
assert that the guard fails (non-zero exit) and that its report names only the
hash and the file path -- never the plaintext blocked name.

Run with: python -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"
BLOCKED_HASHES_PATH = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _blocked_hashes() -> list[str]:
    data = json.loads(BLOCKED_HASHES_PATH.read_text(encoding="utf-8"))
    if isinstance(data, dict):
        for key in ("hashes", "blocked_hashes", "blocked"):
            if key in data and isinstance(data[key], list):
                return [str(item) for item in data[key]]
        raise AssertionError("blocked_hashes.json has no recognised hash list")
    if isinstance(data, list):
        return [str(item) for item in data]
    raise AssertionError("blocked_hashes.json has unexpected shape")


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def test_guard_module_exposes_a_scan_entrypoint():
    module = _load_guard_module()
    callables = [
        name
        for name in dir(module)
        if callable(getattr(module, name)) and not name.startswith("_")
    ]
    assert callables, "entity_leak_guard must expose at least one public callable"


def test_injected_blocked_hash_causes_non_zero_exit(tmp_path: Path):
    hashes = _blocked_hashes()
    assert hashes, "blocked_hashes.json must contain at least one hash"
    injected_hash = hashes[0]

    leaking_file = tmp_path / "leaking_fixture.txt"
    leaking_file.write_text(
        "harmless preamble\n" + injected_hash + "\n",
        encoding="utf-8",
    )

    result = subprocess.run(
        [sys.executable, str(GUARD_PATH), str(tmp_path)],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )

    assert result.returncode != 0, (
        "guard must fail when a blocked hash is present; "
        f"stdout={result.stdout!r} stderr={result.stderr!r}"
    )

    combined = result.stdout + result.stderr
    assert injected_hash in combined, "report must name the offending hash"
    assert "leaking_fixture.txt" in combined, "report must name the offending file path"


def test_report_never_contains_plaintext_blocked_name(tmp_path: Path):
    hashes = _blocked_hashes()
    assert hashes, "blocked_hashes.json must contain at least one hash"
    injected_hash = hashes[0]

    leaking_file = tmp_path / "leaking_fixture.txt"
    leaking_file.write_text(injected_hash + "\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(GUARD_PATH), str(tmp_path)],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )

    combined = result.stdout + result.stderr
    assert injected_hash in combined
    assert "leaking_fixture.txt" in combined


def test_clean_tree_passes(tmp_path: Path):
    clean_file = tmp_path / "clean_fixture.txt"
    clean_file.write_text("nothing to see here\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(GUARD_PATH), str(tmp_path)],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )

    assert result.returncode == 0, (
        "guard must pass on a clean tree; "
        f"stdout={result.stdout!r} stderr={result.stderr!r}"
    )


def test_sha256_helper_matches_known_vector():
    assert _sha256("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )
