#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Deterministic by construction: the salt and the injected fixture are fixed
constants, so every assertion is reproducible.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py")
SALT = "fixed-test-salt-0001"
BLOCKED_NAME = "Zephyrion Quux"


def _digest(name: str, salt: str = SALT) -> str:
    import hashlib

    return hashlib.sha256((salt + name).encode("utf-8")).hexdigest()


def _write_registry(tmp_path, digests):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8"
    )
    return str(registry)


def _run(root, registry, salt=SALT):
    env = dict(os.environ)
    if salt is None:
        env.pop("ENTITY_LEAK_GUARD_SALT", None)
    else:
        env["ENTITY_LEAK_GUARD_SALT"] = salt
    return subprocess.run(
        [sys.executable, SCRIPT, "--root", str(root), "--registry", registry],
        capture_output=True,
        text=True,
        env=env,
    )


def test_injected_blocked_token_is_detected(tmp_path):
    registry = _write_registry(tmp_path, [_digest(BLOCKED_NAME)])
    target = tmp_path / "leak.txt"
    target.write_text("harmless line\n%s\n" % BLOCKED_NAME, encoding="utf-8")

    result = _run(tmp_path, registry)

    assert result.returncode == 1, result.stdout + result.stderr
    assert "LEAK" in result.stdout
    assert "leak.txt:2" in result.stdout
    assert _digest(BLOCKED_NAME)[:12] in result.stdout


def test_report_never_contains_plaintext_name(tmp_path):
    registry = _write_registry(tmp_path, [_digest(BLOCKED_NAME)])
    (tmp_path / "leak.txt").write_text(BLOCKED_NAME + "\n", encoding="utf-8")

    result = _run(tmp_path, registry)

    assert result.returncode == 1
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    registry = _write_registry(tmp_path, [_digest(BLOCKED_NAME)])
    (tmp_path / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

    result = _run(tmp_path, registry)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "compared" in result.stdout
    assert "CLEAN" in result.stdout


def test_plaintext_registry_entry_is_rejected(tmp_path):
    registry = _write_registry(tmp_path, [BLOCKED_NAME])
    (tmp_path / "clean.txt").write_text("ok\n", encoding="utf-8")

    result = _run(tmp_path, registry)

    assert result.returncode == 2
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr


def test_unsalted_digest_does_not_match_salted_registry(tmp_path):
    registry = _write_registry(tmp_path, [_digest(BLOCKED_NAME)])
    (tmp_path / "leak.txt").write_text(BLOCKED_NAME + "\n", encoding="utf-8")

    result = _run(tmp_path, registry, salt=None)

    assert result.returncode == 0, result.stdout + result.stderr


if __name__ == "__main__":
    raise SystemExit(pytest.main([__file__, "-q"]))
