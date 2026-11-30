#!/usr/bin/env python3
"""Acceptance tests for the blind SHA-256 leak guard.

These tests prove the security property that matters (BARCAN-TAG-07):

  * an injected blocked token is detected and the process exits non-zero;
  * the report exposes only file path, line number and hash prefix;
  * a clean tree exits zero and reports how many files and hashes were
    compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name;
  * one implementation covers every surface (code, prompts, logs, context
    bundles) rather than a copy per surface.

Run with::

    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
import sys
from typing import List

import pytest


# ---------------------------------------------------------------------------
# Module loading
# ---------------------------------------------------------------------------

_HERE = os.path.dirname(os.path.abspath(__file__))
_GUARD_PATH = os.path.join(_HERE, "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", _GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------

# A synthetic blocked name. It is not a real entity; it exists only so the
# test can prove the guard matches a hash without printing the name.
BLOCKED_NAME = "Zzyzx Quorbex"


@pytest.fixture()
def blocked_digest() -> str:
    return guard.sha256_hex(BLOCKED_NAME)


@pytest.fixture()
def registry(tmp_path, blocked_digest):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": [blocked_digest]}), encoding="utf-8"
    )
    return str(path)


@pytest.fixture()
def clean_registry(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": []}), encoding="utf-8")
    return str(path)


def _write(root, relative_path: str, content: str) -> str:
    full = os.path.join(str(root), relative_path)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, "w", encoding="utf-8") as handle:
        handle.write(content)
    return full


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def test_registry_rejects_plaintext_entries(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": ["Zzyzx Quorbex"]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_registry_rejects_non_hex_digest(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": ["z" * 64]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_registry_accepts_bare_list(tmp_path, blocked_digest):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps([blocked_digest]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {blocked_digest}


# ---------------------------------------------------------------------------
# Detection
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(tmp_path, registry, blocked_digest):
    _write(tmp_path, "src/leaky.py", "value = '%s'\n" % BLOCKED_NAME)

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path.endswith("leaky.py")
    assert match.line == 1
    assert match.hash_prefix == blocked_digest[: guard.HASH_PREFIX_LEN]


def test_report_contains_no_plaintext(tmp_path, registry):
    _write(tmp_path, "src/leaky.py", "value = '%s'\n" % BLOCKED_NAME)

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(tmp_path), blocked)
    rendered = guard.format_report(report)
    as_json = json.dumps(report.as_dict())

    assert BLOCKED_NAME not in rendered
    assert BLOCKED_NAME not in as_json
    # Individual tokens of the name must not leak either.
    for token in BLOCKED_NAME.split():
        assert token not in rendered
        assert token not in as_json


def test_clean_tree_reports_counts(tmp_path, clean_registry):
    _write(tmp_path, "src/clean.py", "print('hello')\n")
    _write(tmp_path, "docs/notes.md", "# Notes\n")

    blocked = guard.load_blocked_hashes(clean_registry)
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is False
    assert report.files_scanned == 2
    assert report.hashes_compared > 0
    rendered = guard.format_report(report)
    assert "compared" in rendered
    assert "result: CLEAN" in rendered


# ---------------------------------------------------------------------------
# Surface coverage: one implementation, many surfaces
# ---------------------------------------------------------------------------


def test_single_implementation_covers_all_surfaces(tmp_path, registry):
    surfaces = {
        "src/module.py": "x = '%s'\n" % BLOCKED_NAME,
        "prompts/agent.prompt": "name: %s\n" % BLOCKED_NAME,
        "logs/run.log": "2026-01-01 INFO %s\n" % BLOCKED_NAME,
        "context/bundle.json": json.dumps({"name": BLOCKED_NAME}),
    }
    for relative, content in surfaces.items():
        _write(tmp_path, relative, content)

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(tmp_path), blocked)

    hit_paths = sorted(os.path.basename(m.path) for m in report.matches)
    assert hit_paths == ["agent.prompt", "bundle.json", "module.py", "run.log"]


def test_skipped_directories_are_not_walked(tmp_path, registry):
    _write(tmp_path, "node_modules/pkg/index.js", "x = '%s'\n" % BLOCKED_NAME)
    _write(tmp_path, ".eneik/records/leak.json", "%s\n" % BLOCKED_NAME)
    _write(tmp_path, "src/clean.py", "print('ok')\n")

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is False
    assert report.files_scanned == 1


# ---------------------------------------------------------------------------
# CLI exit codes
# ---------------------------------------------------------------------------


def _run_cli(root, registry, extra: List[str] | None = None) -> subprocess.CompletedProcess:
    argv = [
        sys.executable,
        _GUARD_PATH,
        "--root",
        str(root),
        "--registry",
        str(registry),
    ]
    if extra:
        argv.extend(extra)
    return subprocess.run(argv, capture_output=True, text=True, check=False)


def test_cli_exits_non_zero_on_leak(tmp_path, registry):
    _write(tmp_path, "src/leaky.py", "value = '%s'\n" % BLOCKED_NAME)
    result = _run_cli(tmp_path, registry)

    assert result.returncode == 1
    assert "LEAK" in result.stdout
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr


def test_cli_exits_zero_on_clean_tree(tmp_path, clean_registry):
    _write(tmp_path, "src/clean.py", "print('ok')\n")
    result = _run_cli(tmp_path, clean_registry)

    assert result.returncode == 0
    assert "result: CLEAN" in result.stdout
    assert "compared" in result.stdout


def test_cli_exits_two_on_missing_registry(tmp_path):
    _write(tmp_path, "src/clean.py", "print('ok')\n")
    result = _run_cli(tmp_path, tmp_path / "does-not-exist.json")

    assert result.returncode == 2


def test_cli_json_output_has_no_plaintext(tmp_path, registry):
    _write(tmp_path, "src/leaky.py", "value = '%s'\n" % BLOCKED_NAME)
    result = _run_cli(tmp_path, registry, extra=["--json"])

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert BLOCKED_NAME not in result.stdout
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
