#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Each test discharges one acceptance criterion of the Access Guard slice
(BARCAN-TAG-07). The tests never embed a plaintext blocked name in a way
that the guard itself would have to know about: the "blocked name" used in
tests is generated at runtime and only its digest is handed to the guard.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

sys.path.insert(0, HERE)
import entity_leak_guard as guard  # noqa: E402


# A synthetic "blocked name" that exists only inside this test process. It is
# never written to the registry as plaintext; only its digest is.
SYNTHETIC_BLOCKED_NAME = "Zq7-Synthetic-Blocked-Entity-Name"


def _write_registry(tmp_path, digests):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8"
    )
    return str(registry)


def _run_guard(root, registry, extra_args=()):
    return subprocess.run(
        [sys.executable, GUARD, "--root", str(root), "--registry", registry]
        + list(extra_args),
        capture_output=True,
        text=True,
    )


# ---------------------------------------------------------------------------
# AC1: injected blocked token -> non-zero exit, only path/line/hash prefix
# ---------------------------------------------------------------------------


def test_injected_blocked_token_exits_nonzero_and_reports_only_hash(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_BLOCKED_NAME)
    registry = _write_registry(tmp_path, [digest])

    target = tmp_path / "leaky.py"
    target.write_text(
        "# harmless preamble\nvalue = '%s'\n" % SYNTHETIC_BLOCKED_NAME,
        encoding="utf-8",
    )

    result = _run_guard(tmp_path, registry)

    assert result.returncode == 1, result.stderr
    assert "LEAK" in result.stdout
    assert "leaky.py:2" in result.stdout
    assert digest[: guard.HASH_PREFIX_LEN] in result.stdout
    # The guard must never echo the plaintext it matched.
    assert SYNTHETIC_BLOCKED_NAME not in result.stdout
    assert SYNTHETIC_BLOCKED_NAME not in result.stderr


# ---------------------------------------------------------------------------
# AC2: clean tree -> exit zero, report states files and hashes compared
# ---------------------------------------------------------------------------


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    registry = _write_registry(
        tmp_path, [guard.sha256_hex("a-name-that-is-not-present")]
    )
    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    (tmp_path / "clean.md").write_text("# docs\n", encoding="utf-8")

    result = _run_guard(tmp_path, registry)

    assert result.returncode == 0, result.stderr
    assert "result: CLEAN" in result.stdout
    assert "compared" in result.stdout
    assert "across" in result.stdout
    assert "blocked hashes" in result.stdout


def test_json_report_shape_on_clean_tree(tmp_path):
    registry = _write_registry(tmp_path, [])
    (tmp_path / "clean.py").write_text("x = 1\n", encoding="utf-8")

    result = _run_guard(tmp_path, registry, extra_args=["--json"])

    assert result.returncode == 0, result.stderr
    payload = json.loads(result.stdout)
    assert payload["leaked"] is False
    assert payload["files_scanned"] >= 1
    assert payload["hashes_compared"] >= 1
    assert payload["matches"] == []


# ---------------------------------------------------------------------------
# AC3: guard source, stdout and log output never contain a plaintext name
# ---------------------------------------------------------------------------


def test_guard_source_contains_no_plaintext_blocked_name():
    with open(GUARD, "r", encoding="utf-8") as handle:
        source = handle.read()
    assert SYNTHETIC_BLOCKED_NAME not in source


def test_registry_rejects_plaintext_entries(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [SYNTHETIC_BLOCKED_NAME]}),
        encoding="utf-8",
    )

    result = _run_guard(tmp_path, str(registry))

    assert result.returncode == 2
    assert "not a SHA-256 hex digest" in result.stderr
    assert SYNTHETIC_BLOCKED_NAME not in result.stdout


# ---------------------------------------------------------------------------
# AC4: one implementation covers code, prompts, logs and context bundles
# ---------------------------------------------------------------------------


def test_single_implementation_covers_all_surfaces(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_BLOCKED_NAME)
    registry = _write_registry(tmp_path, [digest])

    surfaces = {
        "code.py": "x = '%s'\n" % SYNTHETIC_BLOCKED_NAME,
        "prompt.prompt": "context: %s\n" % SYNTHETIC_BLOCKED_NAME,
        "run.log": "INFO %s\n" % SYNTHETIC_BLOCKED_NAME,
        "bundle.json": json.dumps({"entity": SYNTHETIC_BLOCKED_NAME}),
    }
    for name, body in surfaces.items():
        (tmp_path / name).write_text(body, encoding="utf-8")

    result = _run_guard(tmp_path, registry, extra_args=["--json"])

    assert result.returncode == 1, result.stderr
    payload = json.loads(result.stdout)
    matched_paths = {os.path.basename(m["path"]) for m in payload["matches"]}
    assert matched_paths == set(surfaces)
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert len(match["hash_prefix"]) == guard.HASH_PREFIX_LEN


# ---------------------------------------------------------------------------
# Registry hygiene
# ---------------------------------------------------------------------------


def test_shipped_registry_contains_only_digests():
    shipped = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    digests = guard.load_blocked_hashes(shipped)
    for digest in digests:
        assert len(digest) == 64
        assert all(c in "0123456789abcdef" for c in digest)


def test_missing_registry_is_a_config_error(tmp_path):
    result = _run_guard(tmp_path, str(tmp_path / "does-not-exist.json"))
    assert result.returncode == 2
    assert "registry not found" in result.stderr


if __name__ == "__main__":
    raise SystemExit(pytest.main([__file__, "-q"]))
