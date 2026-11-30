"""Falsification and regression tests for the blind SHA-256 entity leak guard.

BARCAN-TAG-06 (Popper D008): a gate is only proven by deliberately failing it.
These tests inject a blocked token into a temporary fixture tree, hash it at
test time, and assert the guard returns a non-zero exit code and reports only
the hash prefix and file path -- never the plaintext name.

No plaintext blocked name is committed anywhere inside the repository: the
fixture token is generated inside the test and written only into ``tmp_path``.
"""

from __future__ import annotations

import hashlib
import json
import os
import sys

import pytest

# Make ``scripts/`` importable without installing a package.
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A token that exists only inside the test process. It is never written to a
# committed file; it is injected into a tmp_path fixture at runtime.
INJECTED_TOKEN = "Zq7FalsificationTokenXy9"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: str, digests) -> str:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def _write_file(path: str, content: str) -> str:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)
    return path


# ---------------------------------------------------------------------------
# Unit: hash comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_hashlib():
    assert guard.sha256_hex("abc") == _sha256("abc")


def test_normalise_hash_lowercases_and_strips():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


def test_load_blocked_hashes_accepts_valid_digests(tmp_path):
    digest = _sha256(INJECTED_TOKEN)
    registry = _write_registry(str(tmp_path / "blocked.json"), [digest])
    loaded = guard.load_blocked_hashes(registry)
    assert loaded == {digest}


def test_load_blocked_hashes_rejects_plaintext(tmp_path):
    # A registry containing a plaintext name must be refused outright.
    registry = _write_registry(str(tmp_path / "blocked.json"), [INJECTED_TOKEN])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry)


def test_load_blocked_hashes_missing_file_raises(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "does-not-exist.json"))


# ---------------------------------------------------------------------------
# Falsification: injected blocked token must be caught
# ---------------------------------------------------------------------------


def test_scan_detects_injected_blocked_token(tmp_path):
    digest = _sha256(INJECTED_TOKEN)
    target = _write_file(
        str(tmp_path / "src" / "leaky.py"),
        "# harmless comment\nVALUE = '%s'\n" % INJECTED_TOKEN,
    )

    report = guard.scan(str(tmp_path), {digest})

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == target
    assert match.hash_prefix == digest[: guard.HASH_PREFIX_LEN]
    # The report must never carry the plaintext token.
    rendered = guard.format_report(report)
    assert INJECTED_TOKEN not in rendered
    assert digest[: guard.HASH_PREFIX_LEN] in rendered


def test_scan_clean_tree_reports_no_matches(tmp_path):
    _write_file(str(tmp_path / "src" / "clean.py"), "VALUE = 'nothing to see'\n")
    digest = _sha256(INJECTED_TOKEN)

    report = guard.scan(str(tmp_path), {digest})

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned >= 1


# ---------------------------------------------------------------------------
# Integration: CLI exit codes are the gate
# ---------------------------------------------------------------------------


def test_main_returns_nonzero_on_leak(tmp_path, capsys):
    digest = _sha256(INJECTED_TOKEN)
    registry = _write_registry(str(tmp_path / "blocked.json"), [digest])
    _write_file(
        str(tmp_path / "tree" / "leaky.py"),
        "TOKEN = '%s'\n" % INJECTED_TOKEN,
    )

    exit_code = guard.main(
        ["--root", str(tmp_path / "tree"), "--registry", registry]
    )

    assert exit_code == 1
    out = capsys.readouterr().out
    assert "LEAK" in out
    assert INJECTED_TOKEN not in out


def test_main_returns_zero_on_clean_tree(tmp_path):
    digest = _sha256(INJECTED_TOKEN)
    registry = _write_registry(str(tmp_path / "blocked.json"), [digest])
    _write_file(str(tmp_path / "tree" / "clean.py"), "VALUE = 1\n")

    exit_code = guard.main(
        ["--root", str(tmp_path / "tree"), "--registry", registry]
    )

    assert exit_code == 0


def test_main_returns_two_on_missing_registry(tmp_path):
    exit_code = guard.main(
        [
            "--root",
            str(tmp_path),
            "--registry",
            str(tmp_path / "missing.json"),
        ]
    )
    assert exit_code == 2


def test_json_report_contains_no_plaintext(tmp_path, capsys):
    digest = _sha256(INJECTED_TOKEN)
    registry = _write_registry(str(tmp_path / "blocked.json"), [digest])
    _write_file(
        str(tmp_path / "tree" / "leaky.py"),
        "TOKEN = '%s'\n" % INJECTED_TOKEN,
    )

    exit_code = guard.main(
        [
            "--root",
            str(tmp_path / "tree"),
            "--registry",
            registry,
            "--json",
        ]
    )

    assert exit_code == 1
    payload = json.loads(capsys.readouterr().out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["hash_prefix"] == digest[: guard.HASH_PREFIX_LEN]
    assert INJECTED_TOKEN not in json.dumps(payload)
