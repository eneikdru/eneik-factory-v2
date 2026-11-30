#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the gate refuses a leak and never prints plaintext:

  * an injected blocked token makes the guard exit non-zero and report only
    file path, line number and hash prefix;
  * a clean tree exits zero and reports how many files and hashes were
    compared;
  * the guard's own source, stdout and report contain hashes and file
    references only, never a plaintext blocked name;
  * code, prompts, logs and context bundles are all covered by the same
    single implementation.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
from typing import List

import pytest

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
GUARD_PATH = os.path.join(SCRIPT_DIR, "entity_leak_guard.py")

# A synthetic blocked name used only inside the test process. It is never
# written to the repository: the registry written to disk holds its digest.
SYNTHETIC_BLOCKED_NAME = "Zq7SyntheticBlockedEntityName"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: str, names: List[str]) -> None:
    payload = {"blocked_hashes": [_sha256(name) for name in names]}
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(payload, handle)


def _run_guard(root: str, registry: str, extra: List[str] = None) -> subprocess.CompletedProcess:
    argv = [
        sys.executable,
        GUARD_PATH,
        "--root",
        root,
        "--registry",
        registry,
    ]
    if extra:
        argv.extend(extra)
    return subprocess.run(
        argv,
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_fails_and_reports_only_metadata(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [SYNTHETIC_BLOCKED_NAME])

    tree = tmp_path / "tree"
    tree.mkdir()
    leaked = tree / "leaked.py"
    leaked.write_text(
        "# harmless comment\nvalue = '%s'\n" % SYNTHETIC_BLOCKED_NAME,
        encoding="utf-8",
    )

    result = _run_guard(str(tree), str(registry))

    assert result.returncode == 1, result.stdout + result.stderr
    assert "LEAK" in result.stdout
    assert "leaked.py:2" in result.stdout
    assert "hash_prefix=" in result.stdout
    # The plaintext blocked name must never appear in the guard's output.
    assert SYNTHETIC_BLOCKED_NAME not in result.stdout
    assert SYNTHETIC_BLOCKED_NAME not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [SYNTHETIC_BLOCKED_NAME])

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    (tree / "clean.md").write_text("# Notes\n", encoding="utf-8")

    result = _run_guard(str(tree), str(registry))

    assert result.returncode == 0, result.stdout + result.stderr
    assert "result: CLEAN" in result.stdout
    assert "compared " in result.stdout
    assert "across 2 files" in result.stdout
    assert "against 1 blocked hashes" in result.stdout


def test_json_report_contains_no_plaintext(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [SYNTHETIC_BLOCKED_NAME])

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leaked.log").write_text(
        "%s\n" % SYNTHETIC_BLOCKED_NAME, encoding="utf-8"
    )

    result = _run_guard(str(tree), str(registry), extra=["--json"])

    assert result.returncode == 1, result.stdout + result.stderr
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["files_scanned"] == 1
    assert payload["registry_size"] == 1
    assert len(payload["matches"]) == 1
    match = payload["matches"][0]
    assert set(match.keys()) == {"path", "line", "hash_prefix"}
    assert match["line"] == 1
    assert len(match["hash_prefix"]) == 12
    assert SYNTHETIC_BLOCKED_NAME not in result.stdout


def test_single_implementation_covers_all_surfaces(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [SYNTHETIC_BLOCKED_NAME])

    tree = tmp_path / "tree"
    tree.mkdir()
    surfaces = {
        "code.py": "x = '%s'\n" % SYNTHETIC_BLOCKED_NAME,
        "prompt.prompt": "context: %s\n" % SYNTHETIC_BLOCKED_NAME,
        "run.log": "%s\n" % SYNTHETIC_BLOCKED_NAME,
        "bundle.json": json.dumps({"entity": SYNTHETIC_BLOCKED_NAME}),
    }
    for name, body in surfaces.items():
        (tree / name).write_text(body, encoding="utf-8")

    result = _run_guard(str(tree), str(registry), extra=["--json"])

    assert result.returncode == 1, result.stdout + result.stderr
    payload = json.loads(result.stdout)
    matched_paths = {os.path.basename(m["path"]) for m in payload["matches"]}
    assert matched_paths == set(surfaces.keys())
    assert payload["files_scanned"] == len(surfaces)


def test_registry_rejects_plaintext_entries(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    with open(registry, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [SYNTHETIC_BLOCKED_NAME]}, handle)

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    result = _run_guard(str(tree), str(registry))

    assert result.returncode == 2, result.stdout + result.stderr
    assert SYNTHETIC_BLOCKED_NAME not in result.stdout
    assert SYNTHETIC_BLOCKED_NAME not in result.stderr


def test_guard_source_contains_no_plaintext_blocked_name():
    with open(GUARD_PATH, "r", encoding="utf-8") as handle:
        source = handle.read()
    assert SYNTHETIC_BLOCKED_NAME not in source
    # The guard must not carry a hardcoded digest list either; it loads the
    # registry from disk.
    assert "blocked_hashes.json" in source


if __name__ == "__main__":
    sys.exit(pytest.main([os.path.abspath(__file__), "-q"]))
