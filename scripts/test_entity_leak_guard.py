#!/usr/bin/env python3
"""Acceptance tests for the blind SHA-256 leak guard.

These tests prove the guard's contract without ever committing a plaintext
blocked name: the plaintext is generated inside the test, hashed in-process,
and only the digest is written to a temporary registry.

Covered acceptance criteria (BARCAN-TAG-07):
  * injected blocked token -> non-zero exit, report limited to path/line/hash
    prefix;
  * clean tree -> exit zero, report states how many files and hashes were
    compared;
  * guard source, stdout and log output contain hashes and file references
    only, never a plaintext blocked name;
  * one implementation covers code, prompts, logs and context bundles.
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import sys
from contextlib import redirect_stderr, redirect_stdout

import pytest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A synthetic plaintext that exists only inside this test process. It is never
# written to disk in cleartext and never committed.
SYNTHETIC_BLOCKED_NAME = "Zq7SyntheticBlockedEntityName"


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(tmp_path, names):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_digest(n) for n in names]}),
        encoding="utf-8",
    )
    return str(registry)


def _run_main(argv):
    """Run guard.main capturing stdout/stderr; return (code, out, err)."""

    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def test_registry_rejects_plaintext_entries(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [SYNTHETIC_BLOCKED_NAME]}),
        encoding="utf-8",
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_registry_accepts_hex_digests(tmp_path):
    path = _write_registry(tmp_path, [SYNTHETIC_BLOCKED_NAME])
    loaded = guard.load_blocked_hashes(path)
    assert loaded == {_digest(SYNTHETIC_BLOCKED_NAME)}


# ---------------------------------------------------------------------------
# Leak detection
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_and_exit_is_nonzero(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_BLOCKED_NAME])
    target = tmp_path / "artefact.py"
    target.write_text(
        "# harmless preamble\nvalue = '%s'\n" % SYNTHETIC_BLOCKED_NAME,
        encoding="utf-8",
    )

    code, out, err = _run_main(
        ["--root", str(tmp_path), "--registry", registry]
    )

    assert code == 1, "guard must exit non-zero on a detected leak"
    assert "LEAK" in out
    assert str(target) in out
    assert ":2" in out
    assert _digest(SYNTHETIC_BLOCKED_NAME)[: guard.HASH_PREFIX_LEN] in out
    # The plaintext must never appear in the report.
    assert SYNTHETIC_BLOCKED_NAME not in out
    assert SYNTHETIC_BLOCKED_NAME not in err


def test_json_report_carries_only_path_line_and_hash_prefix(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_BLOCKED_NAME])
    target = tmp_path / "artefact.md"
    target.write_text(SYNTHETIC_BLOCKED_NAME + "\n", encoding="utf-8")

    code, out, _ = _run_main(
        ["--root", str(tmp_path), "--registry", registry, "--json"]
    )

    assert code == 1
    payload = json.loads(out)
    assert payload["leaked"] is True
    assert payload["matches"], "expected at least one match"
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert len(match["hash_prefix"]) == guard.HASH_PREFIX_LEN
    assert SYNTHETIC_BLOCKED_NAME not in out


# ---------------------------------------------------------------------------
# Clean tree
# ---------------------------------------------------------------------------


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_BLOCKED_NAME])
    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    (tmp_path / "clean.md").write_text("# notes\n", encoding="utf-8")

    code, out, _ = _run_main(
        ["--root", str(tmp_path), "--registry", registry]
    )

    assert code == 0
    assert "result: CLEAN" in out
    assert "compared" in out
    assert "files" in out
    assert SYNTHETIC_BLOCKED_NAME not in out


def test_quiet_mode_relies_on_exit_code_only(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_BLOCKED_NAME])
    (tmp_path / "clean.py").write_text("x = 1\n", encoding="utf-8")

    code, out, _ = _run_main(
        ["--root", str(tmp_path), "--registry", registry, "--quiet"]
    )

    assert code == 0
    assert out == ""


# ---------------------------------------------------------------------------
# Single implementation across surfaces
# ---------------------------------------------------------------------------


def test_all_surfaces_are_covered_by_one_walk(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_BLOCKED_NAME])
    surfaces = {
        "code.py": "%s\n" % SYNTHETIC_BLOCKED_NAME,
        "prompt.prompt": "%s\n" % SYNTHETIC_BLOCKED_NAME,
        "run.log": "%s\n" % SYNTHETIC_BLOCKED_NAME,
        "bundle.json": json.dumps({"ctx": SYNTHETIC_BLOCKED_NAME}),
    }
    for name, body in surfaces.items():
        (tmp_path / name).write_text(body, encoding="utf-8")

    code, out, _ = _run_main(
        ["--root", str(tmp_path), "--registry", registry, "--json"]
    )

    assert code == 1
    payload = json.loads(out)
    hit_paths = {os.path.basename(m["path"]) for m in payload["matches"]}
    assert hit_paths == set(surfaces), (
        "every surface must be covered by the same walk; got %r" % hit_paths
    )
    assert SYNTHETIC_BLOCKED_NAME not in out


# ---------------------------------------------------------------------------
# The guard's own source is blind
# ---------------------------------------------------------------------------


def test_guard_source_contains_no_plaintext_blocked_name():
    source_path = os.path.abspath(guard.__file__)
    with open(source_path, "r", encoding="utf-8") as handle:
        source = handle.read()
    assert SYNTHETIC_BLOCKED_NAME not in source
    # The guard must not carry a hardcoded registry of names either.
    assert "blocked_names" not in source


def test_missing_registry_is_a_config_error(tmp_path):
    code, _, err = _run_main(
        ["--root", str(tmp_path), "--registry", str(tmp_path / "nope.json")]
    )
    assert code == 2
    assert "registry" in err.lower()
