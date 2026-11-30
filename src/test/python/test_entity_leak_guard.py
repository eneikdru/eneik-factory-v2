#!/usr/bin/env python3
"""Falsification and regression suite for scripts/entity_leak_guard.py.

Design notes (BARCAN-TAG-06):
  * Every blocked token used here is synthesised at runtime and only its
    SHA-256 digest is ever written to disk. No plaintext blocked name is
    committed to the repository, so the suite cannot itself become a leak.
  * The tests drive the real CLI entry point (``main(argv)``) so the exit
    code under assertion is the actual gate signal, not a mock.
  * The suite is deliberately falsifying: it injects a blocked token into a
    seeded tree and asserts the guard FAILS. A guard that only ever passes
    is not verified.

Run with:
    python3 -m pytest src/test/python/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import importlib.util
import json
import os
import sys
from typing import Iterator, List

import pytest


# ---------------------------------------------------------------------------
# Module loading: import scripts/entity_leak_guard.py by path so the test does
# not depend on the repository root being on sys.path or on a package layout.
# ---------------------------------------------------------------------------

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------

# Synthetic blocked names. These are invented for the test and are not real
# blocked entities; they exist only so the guard has something to match.
SYNTHETIC_BLOCKED_TOKEN = "Zq7SyntheticBlockedTokenXy9"
SYNTHETIC_SECOND_TOKEN = "Wm4AnotherSyntheticBlockedName"


def _write_registry(path: str, plaintext_tokens: List[str]) -> None:
    """Write a registry containing only SHA-256 digests of the tokens."""

    digests = [guard.sha256_hex(token) for token in plaintext_tokens]
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": digests}, handle)


@pytest.fixture()
def registry_path(tmp_path) -> str:
    path = str(tmp_path / "blocked_hashes.json")
    _write_registry(path, [SYNTHETIC_BLOCKED_TOKEN])
    return path


@pytest.fixture()
def clean_tree(tmp_path) -> str:
    """A tree with scannable files that contain no blocked token."""

    root = tmp_path / "clean"
    root.mkdir()
    (root / "module.py").write_text(
        "def harmless_function():\n    return 'nothing to see here'\n",
        encoding="utf-8",
    )
    (root / "notes.md").write_text(
        "# Notes\n\nOrdinary documentation text.\n",
        encoding="utf-8",
    )
    return str(root)


@pytest.fixture()
def leaking_tree(tmp_path) -> str:
    """A tree seeded with the synthetic blocked token in a scannable file."""

    root = tmp_path / "leaking"
    root.mkdir()
    (root / "clean.py").write_text(
        "value = 1\n",
        encoding="utf-8",
    )
    (root / "leak.py").write_text(
        "# injected leak follows\n"
        "LEAKED = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
        encoding="utf-8",
    )
    return str(root)


# ---------------------------------------------------------------------------
# Unit tests: hashing and registry validation
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
    assert digest == guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_sha256_hex_distinguishes_tokens():
    assert guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN) != guard.sha256_hex(
        SYNTHETIC_SECOND_TOKEN
    )


def test_normalise_hash_lowercases_and_strips():
    raw = "  " + guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN).upper() + "\n"
    assert guard.normalise_hash(raw) == guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)


def test_load_blocked_hashes_accepts_object_form(registry_path):
    blocked = guard.load_blocked_hashes(registry_path)
    assert blocked == {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    path = str(tmp_path / "list_registry.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump([guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)], handle)
    assert guard.load_blocked_hashes(path) == {
        guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
    }


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    """A registry holding a plaintext name must be refused, not silently used."""

    path = str(tmp_path / "plaintext_registry.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [SYNTHETIC_BLOCKED_TOKEN]}, handle)
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path):
    path = str(tmp_path / "bad_registry.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [12345]}, handle)
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


# ---------------------------------------------------------------------------
# Unit tests: candidate extraction and hash comparison
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_and_pair():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_scan_line_records_match_for_blocked_token():
    blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line(
        "LEAKED = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
        blocked,
        "some/file.py",
        7,
        report,
    )
    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "some/file.py"
    assert match.line == 7
    assert match.hash_prefix == guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)[:12]


def test_scan_line_records_no_match_for_clean_line():
    blocked = {guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("harmless = 1\n", blocked, "some/file.py", 1, report)
    assert report.leaked is False
    assert report.matches == []
    assert report.hashes_compared > 0


def test_match_as_dict_carries_no_plaintext():
    match = guard.Match(path="a/b.py", line=3, hash_prefix="deadbeefcafe")
    payload = match.as_dict()
    assert payload == {
        "path": "a/b.py",
        "line": 3,
        "hash_prefix": "deadbeefcafe",
    }
    assert SYNTHETIC_BLOCKED_TOKEN not in json.dumps(payload)


# ---------------------------------------------------------------------------
# Integration tests: the CLI is the gate
# ---------------------------------------------------------------------------


def test_cli_exit_zero_on_clean_tree(clean_tree, registry_path, capsys):
    exit_code = guard.main(
        ["--root", clean_tree, "--registry", registry_path]
    )
    captured = capsys.readouterr()
    assert exit_code == 0
    assert "result: CLEAN" in captured.out
    assert SYNTHETIC_BLOCKED_TOKEN not in captured.out
    assert SYNTHETIC_BLOCKED_TOKEN not in captured.err


def test_cli_exit_non_zero_on_seeded_leak(leaking_tree, registry_path, capsys):
    """Falsification: an injected blocked token must make the gate fail."""

    exit_code = guard.main(
        ["--root", leaking_tree, "--registry", registry_path]
    )
    captured = capsys.readouterr()
    assert exit_code == 1
    assert "LEAK DETECTED" in captured.out
    assert "leak.py" in captured.out
    assert guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)[:12] in captured.out
    # The report must never echo the plaintext blocked name.
    assert SYNTHETIC_BLOCKED_TOKEN not in captured.out
    assert SYNTHETIC_BLOCKED_TOKEN not in captured.err


def test_cli_json_report_names_only_hash_and_path(
    leaking_tree, registry_path, capsys
):
    exit_code = guard.main(
        ["--root", leaking_tree, "--registry", registry_path, "--json"]
    )
    captured = capsys.readouterr()
    assert exit_code == 1
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
    assert payload["registry_size"] == 1
    assert len(payload["matches"]) >= 1
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert match["path"].endswith("leak.py")
        assert len(match["hash_prefix"]) == 12
    assert SYNTHETIC_BLOCKED_TOKEN not in captured.out


def test_cli_quiet_still_returns_gate_exit_code(
    leaking_tree, registry_path, capsys
):
    exit_code = guard.main(
        ["--root", leaking_tree, "--registry", registry_path, "--quiet"]
    )
    captured = capsys.readouterr()
    assert exit_code == 1
    assert captured.out == ""


def test_cli_usage_error_returns_two(tmp_path, clean_tree, capsys):
    exit_code = guard.main(
        [
            "--root",
            clean_tree,
            "--registry",
            str(tmp_path / "does-not-exist.json"),
        ]
    )
    captured = capsys.readouterr()
    assert exit_code == 2
    assert "entity_leak_guard:" in captured.err


def test_cli_does_not_scan_skipped_directories(tmp_path, registry_path):
    """A blocked token inside a skipped directory must not trip the gate."""

    root = tmp_path / "tree"
    (root / "node_modules").mkdir(parents=True)
    (root / "node_modules" / "vendored.py").write_text(
        "LEAKED = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
        encoding="utf-8",
    )
    (root / "app.py").write_text("value = 1\n", encoding="utf-8")
    exit_code = guard.main(["--root", str(root), "--registry", registry_path])
    assert exit_code == 0


# ---------------------------------------------------------------------------
# Regression: the committed registry holds digests only
# ---------------------------------------------------------------------------


def test_committed_registry_contains_only_digests():
    """No test may depend on a plaintext blocked name in the repository."""

    committed = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    if not os.path.isfile(committed):
        pytest.skip("committed blocked-hash registry not present in this tree")
    blocked = guard.load_blocked_hashes(committed)
    for digest in blocked:
        assert len(digest) == 64
        assert all(c in "0123456789abcdef" for c in digest)


def test_committed_registry_does_not_contain_synthetic_tokens():
    committed = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    if not os.path.isfile(committed):
        pytest.skip("committed blocked-hash registry not present in this tree")
    with open(committed, "r", encoding="utf-8") as handle:
        raw = handle.read()
    assert SYNTHETIC_BLOCKED_TOKEN not in raw
    assert SYNTHETIC_SECOND_TOKEN not in raw
