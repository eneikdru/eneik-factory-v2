"""Falsification tests for scripts/entity_leak_guard.py.

These tests are written to fail when the gate is broken. Each test seeds a
synthetic token, computes its SHA-256 digest at test time, and registers only
the digest. No plaintext blocked name is ever committed to the repository.
"""

from __future__ import annotations

import importlib.util
import json
import os
import sys

import pytest


REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


# A synthetic token that exists only inside the test process. It is not a real
# blocked name and is never written to the repository as a registry entry.
SYNTHETIC_TOKEN = "zzq-synthetic-leak-token-7f3a"


def _write_registry(tmp_path, digests):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8"
    )
    return str(registry)


def _seed_tree(tmp_path, filename, content):
    tree = tmp_path / "tree"
    tree.mkdir()
    target = tree / filename
    target.write_text(content, encoding="utf-8")
    return str(tree), str(target)


# ---------------------------------------------------------------------------
# Hash comparison: the guard must catch an injected blocked token.
# ---------------------------------------------------------------------------


def test_injected_blocked_token_is_detected(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path, [digest])
    root, target = _seed_tree(
        tmp_path, "leak.py", "value = '%s'\n" % SYNTHETIC_TOKEN
    )

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(root, blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == target
    assert match.hash_prefix == digest[: guard.HASH_PREFIX_LEN]


def test_report_names_only_hash_and_path(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path, [digest])
    root, _ = _seed_tree(
        tmp_path, "leak.md", "prefix %s suffix\n" % SYNTHETIC_TOKEN
    )

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(root, blocked)
    rendered = guard.format_report(report)

    assert SYNTHETIC_TOKEN not in rendered
    assert digest[: guard.HASH_PREFIX_LEN] in rendered
    assert "leak.md" in rendered


def test_clean_tree_reports_no_matches(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path, [digest])
    root, _ = _seed_tree(tmp_path, "clean.py", "value = 'harmless'\n")

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(root, blocked)

    assert report.leaked is False
    assert report.matches == []


# ---------------------------------------------------------------------------
# Registry validation: a plaintext entry must be rejected.
# ---------------------------------------------------------------------------


def test_registry_rejects_plaintext_entry(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_TOKEN])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry)


def test_registry_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


# ---------------------------------------------------------------------------
# CLI exit codes: the gate is the exit code.
# ---------------------------------------------------------------------------


def test_cli_returns_non_zero_on_leak(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path, [digest])
    root, _ = _seed_tree(
        tmp_path, "leak.py", "value = '%s'\n" % SYNTHETIC_TOKEN
    )

    exit_code = guard.main(
        ["--root", root, "--registry", registry, "--quiet"]
    )
    assert exit_code == 1


def test_cli_returns_zero_on_clean_tree(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path, [digest])
    root, _ = _seed_tree(tmp_path, "clean.py", "value = 'harmless'\n")

    exit_code = guard.main(
        ["--root", root, "--registry", registry, "--quiet"]
    )
    assert exit_code == 0


def test_cli_returns_two_on_bad_registry(tmp_path):
    registry = _write_registry(tmp_path, [SYNTHETIC_TOKEN])
    root, _ = _seed_tree(tmp_path, "clean.py", "value = 'harmless'\n")

    exit_code = guard.main(
        ["--root", root, "--registry", registry, "--quiet"]
    )
    assert exit_code == 2
