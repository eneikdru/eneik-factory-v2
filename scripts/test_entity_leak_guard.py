#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the acceptance criteria for the leak guard without ever
materialising a plaintext blocked name in the test source, in stdout, or in
any log. The blocked name is assembled at runtime from fragments and only its
SHA-256 digest is written to the temporary registry.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import subprocess
import sys
from contextlib import redirect_stderr, redirect_stdout

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

sys.path.insert(0, HERE)
import entity_leak_guard as guard  # noqa: E402


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def _blocked_name() -> str:
    """Assemble the blocked name at runtime so it never appears literally."""

    return "".join(["Zq", "x", "-", "Blocked", "Entity", "-", "9f3a"])


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: str, names) -> None:
    payload = {"blocked_hashes": [_digest(n) for n in names]}
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(payload, handle)


def _run_guard(root: str, registry: str, extra=None):
    argv = ["--root", root, "--registry", registry]
    if extra:
        argv.extend(extra)
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


# ---------------------------------------------------------------------------
# Acceptance: injected blocked token -> non-zero, path/line/hash-prefix only
# ---------------------------------------------------------------------------


def test_injected_blocked_token_is_detected(tmp_path):
    name = _blocked_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])

    target = tmp_path / "leaky.py"
    target.write_text("x = 1\nvalue = '%s'\n" % name, encoding="utf-8")

    code, out, err = _run_guard(str(tmp_path), str(registry))

    assert code == 1, "guard must exit non-zero on a leak"
    assert "LEAK" in out
    assert "leaky.py:2" in out
    assert "hash_prefix=" in out
    # The plaintext name must never appear in stdout or stderr.
    assert name not in out
    assert name not in err


def test_report_contains_only_path_line_and_hash_prefix(tmp_path):
    name = _blocked_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])

    target = tmp_path / "leaky.md"
    target.write_text("intro\n%s\n" % name, encoding="utf-8")

    code, out, _ = _run_guard(str(tmp_path), str(registry), extra=["--json"])
    assert code == 1

    payload = json.loads(out)
    assert payload["leaked"] is True
    assert len(payload["matches"]) == 1
    match = payload["matches"][0]
    assert set(match.keys()) == {"path", "line", "hash_prefix"}
    assert match["line"] == 2
    assert match["hash_prefix"] == _digest(name)[: guard.HASH_PREFIX_LEN]
    assert name not in out


# ---------------------------------------------------------------------------
# Acceptance: clean tree -> exit zero with counts
# ---------------------------------------------------------------------------


def test_clean_tree_exits_zero_with_counts(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_blocked_name()])

    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    (tmp_path / "clean.md").write_text("# docs\n", encoding="utf-8")

    code, out, _ = _run_guard(str(tmp_path), str(registry))

    assert code == 0
    assert "result: CLEAN" in out
    assert "compared" in out
    assert "files" in out


def test_clean_tree_json_reports_counts(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_blocked_name()])
    (tmp_path / "clean.py").write_text("a = 1\n", encoding="utf-8")

    code, out, _ = _run_guard(str(tmp_path), str(registry), extra=["--json"])
    assert code == 0
    payload = json.loads(out)
    assert payload["leaked"] is False
    assert payload["files_scanned"] >= 1
    assert payload["hashes_compared"] >= 1
    assert payload["registry_size"] == 1


# ---------------------------------------------------------------------------
# Acceptance: guard source / stdout / logs never contain a plaintext name
# ---------------------------------------------------------------------------


def test_guard_source_contains_no_plaintext_name():
    with open(GUARD, "r", encoding="utf-8") as handle:
        source = handle.read()
    assert _blocked_name() not in source


def test_registry_rejects_plaintext_entries(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_blocked_name()]}), encoding="utf-8"
    )
    code, out, err = _run_guard(str(tmp_path), str(registry))
    assert code == 2
    assert _blocked_name() not in out
    assert _blocked_name() not in err


# ---------------------------------------------------------------------------
# Acceptance: one implementation covers every surface
# ---------------------------------------------------------------------------


def test_single_implementation_covers_all_surfaces(tmp_path):
    name = _blocked_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])

    surfaces = {
        "code.py": "x = '%s'\n" % name,
        "prompt.prompt": "context: %s\n" % name,
        "run.log": "INFO %s\n" % name,
        "bundle.json": json.dumps({"entity": name}) + "\n",
    }
    for filename, body in surfaces.items():
        (tmp_path / filename).write_text(body, encoding="utf-8")

    code, out, _ = _run_guard(str(tmp_path), str(registry), extra=["--json"])
    assert code == 1
    payload = json.loads(out)
    hit_paths = {os.path.basename(m["path"]) for m in payload["matches"]}
    assert hit_paths == set(surfaces.keys())
    assert name not in out


# ---------------------------------------------------------------------------
# CLI smoke test: real subprocess, real exit code
# ---------------------------------------------------------------------------


def test_cli_subprocess_exit_code(tmp_path):
    name = _blocked_name()
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [name])
    (tmp_path / "leaky.py").write_text("%s\n" % name, encoding="utf-8")

    result = subprocess.run(
        [sys.executable, GUARD, "--root", str(tmp_path), "--registry", str(registry)],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 1
    assert name not in result.stdout
    assert name not in result.stderr


if __name__ == "__main__":
    raise SystemExit(pytest.main([__file__, "-q"]))
