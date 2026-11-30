#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the acceptance criteria of the leak-guard slice:

  * an injected blocked token makes the guard exit non-zero and report only
    file path, line number and hash prefix;
  * a clean tree makes the guard exit zero and state how many files and
    hashes were compared;
  * neither the guard's source, its stdout, nor its report ever contains a
    plaintext blocked name;
  * code, prompts, logs and context bundles are all covered by the same
    single implementation.

All blocked names used here are synthetic tokens generated inside the test
process. No real entity name is ever written to disk or to the repository.
"""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
import sys
import uuid
from typing import List

import pytest


SCRIPT_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")


def _load_guard_module():
    """Import scripts/entity_leak_guard.py as a module for unit-level checks."""

    spec = importlib.util.spec_from_file_location("entity_leak_guard", SCRIPT_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _synthetic_name() -> str:
    """Return a unique, obviously synthetic blocked name for this test run."""

    return "Zq" + uuid.uuid4().hex


def _write_registry(path: str, names: List[str]) -> List[str]:
    """Write a registry containing only the SHA-256 digests of ``names``."""

    guard = _load_guard_module()
    digests = [guard.sha256_hex(name) for name in names]
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": digests}, handle)
    return digests


def _run_guard(root: str, registry: str, extra_args: List[str] | None = None):
    """Run the guard as a subprocess and return the completed process."""

    argv = [sys.executable, SCRIPT_PATH, "--root", root, "--registry", registry]
    if extra_args:
        argv.extend(extra_args)
    return subprocess.run(argv, capture_output=True, text=True, check=False)


def test_injected_token_exits_non_zero_and_reports_only_hash(tmp_path):
    """A file containing a blocked token must fail the gate without leaking it."""

    name = _synthetic_name()
    registry = tmp_path / "blocked_hashes.json"
    digests = _write_registry(str(registry), [name])

    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    leaked_file = scan_root / "leaked.py"
    leaked_file.write_text("# harmless comment\nVALUE = '%s'\n" % name, encoding="utf-8")

    result = _run_guard(str(scan_root), str(registry))

    assert result.returncode == 1, result.stderr
    assert "LEAK" in result.stdout
    assert str(leaked_file) in result.stdout
    assert ":2" in result.stdout
    assert digests[0][:12] in result.stdout
    # The plaintext name must never appear in the guard's output.
    assert name not in result.stdout
    assert name not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    """A clean tree must pass and state how many files and hashes were compared."""

    name = _synthetic_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])

    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    (scan_root / "clean.py").write_text("print('nothing to see')\n", encoding="utf-8")
    (scan_root / "clean.md").write_text("# Notes\n\nAll clear.\n", encoding="utf-8")

    result = _run_guard(str(scan_root), str(registry))

    assert result.returncode == 0, result.stderr
    assert "result: CLEAN" in result.stdout
    assert "compared" in result.stdout
    assert "across 2 files" in result.stdout
    assert "against 1 blocked hashes" in result.stdout
    assert name not in result.stdout


def test_json_report_contains_no_plaintext(tmp_path):
    """The JSON report must carry only path, line and hash prefix."""

    name = _synthetic_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])

    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    (scan_root / "leaked.log").write_text("event=%s\n" % name, encoding="utf-8")

    result = _run_guard(str(scan_root), str(registry), ["--json"])

    assert result.returncode == 1, result.stderr
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert len(payload["matches"]) == 1
    match = payload["matches"][0]
    assert set(match.keys()) == {"path", "line", "hash_prefix"}
    assert len(match["hash_prefix"]) == 12
    assert name not in result.stdout


def test_single_implementation_covers_all_surfaces(tmp_path):
    """Code, prompts, logs and context bundles are all scanned by one walk."""

    name = _synthetic_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])

    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    surfaces = {
        "code.py": "x = '%s'\n" % name,
        "prompt.prompt": "context: %s\n" % name,
        "run.log": "INFO %s\n" % name,
        "bundle.jsonl": json.dumps({"entity": name}) + "\n",
    }
    for filename, content in surfaces.items():
        (scan_root / filename).write_text(content, encoding="utf-8")

    result = _run_guard(str(scan_root), str(registry))

    assert result.returncode == 1, result.stderr
    for filename in surfaces:
        assert str(scan_root / filename) in result.stdout
    assert name not in result.stdout


def test_registry_rejects_plaintext_entries(tmp_path):
    """A registry containing a plaintext name must be refused (exit 2)."""

    registry = tmp_path / "blocked_hashes.json"
    with open(registry, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [_synthetic_name()]}, handle)

    scan_root = tmp_path / "tree"
    scan_root.mkdir()
    (scan_root / "clean.py").write_text("pass\n", encoding="utf-8")

    result = _run_guard(str(scan_root), str(registry))

    assert result.returncode == 2
    assert "refusing to load" in result.stderr


def test_guard_source_contains_no_plaintext_blocked_name():
    """The guard's own source must not embed any blocked plaintext name."""

    with open(SCRIPT_PATH, "r", encoding="utf-8") as handle:
        source = handle.read()

    # The guard may only reference hashes; assert it never builds a name list.
    assert "blocked_names" not in source
    assert "plaintext_names" not in source


if __name__ == "__main__":
    sys.exit(pytest.main([__file__, "-q"]))
