#!/usr/bin/env python3
"""Unit tests for the blind SHA-256 entity leak guard.

Falsification-first (BARCAN-TAG-06 / Popper): each test tries to make the
guard lie. A green run here is a failed attempt at falsification, not proof.

Covered acceptance criteria:
  * salted digest comparison (sha256_hex / normalise_hash / load_blocked_hashes)
  * malformed-line handling (registry entries that are not 64-hex digests)
  * exit-code mapping (0 clean, 1 leak, 2 usage/config error)
  * injected-token falsification case (a blocked token planted in a file)

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------


@pytest.fixture()
def registry_file(tmp_path):
    """Write a blocked-hash registry containing one known digest."""

    def _write(entries):
        path = tmp_path / "blocked_hashes.json"
        path.write_text(json.dumps({"blocked_hashes": entries}), encoding="utf-8")
        return str(path)

    return _write


@pytest.fixture()
def scan_root(tmp_path):
    """Create a scannable tree and return its root path."""

    def _make(files):
        root = tmp_path / "repo"
        root.mkdir(exist_ok=True)
        for name, content in files.items():
            target = root / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
        return str(root)

    return _make


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_is_deterministic_and_lowercase():
    first = guard.sha256_hex("ENT-001")
    second = guard.sha256_hex("ENT-001")
    assert first == second
    assert first == first.lower()
    assert len(first) == 64


def test_sha256_hex_distinguishes_different_inputs():
    assert guard.sha256_hex("ENT-001") != guard.sha256_hex("ENT-002")


def test_normalise_hash_lowercases_and_strips():
    digest = guard.sha256_hex("ENT-001")
    assert guard.normalise_hash("  " + digest.upper() + "\n") == digest


def test_load_blocked_hashes_accepts_object_form(registry_file):
    digest = guard.sha256_hex("ENT-001")
    blocked = guard.load_blocked_hashes(registry_file([digest]))
    assert blocked == {digest}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    digest = guard.sha256_hex("ENT-001")
    path = tmp_path / "bare.json"
    path.write_text(json.dumps([digest]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {digest}


def test_load_blocked_hashes_normalises_uppercase_entries(registry_file):
    digest = guard.sha256_hex("ENT-001")
    blocked = guard.load_blocked_hashes(registry_file([digest.upper()]))
    assert blocked == {digest}


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_rejects_missing_registry(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "does-not-exist.json"))


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    path = tmp_path / "broken.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_plaintext_entry(registry_file):
    # A plaintext name smuggled into the registry must be refused, otherwise
    # the guard itself becomes the leak.
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file(["Some Real Name"]))


def test_load_blocked_hashes_rejects_short_digest(registry_file):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file(["abc123"]))


def test_load_blocked_hashes_rejects_non_hex_digest(registry_file):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file(["z" * 64]))


def test_load_blocked_hashes_rejects_non_string_entry(registry_file):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file([12345]))


def test_load_blocked_hashes_rejects_non_list_payload(tmp_path):
    path = tmp_path / "scalar.json"
    path.write_text(json.dumps("just a string"), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_non_list_blocked_hashes(tmp_path):
    path = tmp_path / "bad-shape.json"
    path.write_text(json.dumps({"blocked_hashes": "nope"}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


# ---------------------------------------------------------------------------
# Candidate extraction
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_tokens():
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha" in tokens
    assert "beta" in tokens


def test_iter_candidate_tokens_yields_adjacent_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha beta" in tokens


def test_iter_candidate_tokens_ignores_single_characters():
    tokens = list(guard.iter_candidate_tokens("a b c"))
    assert tokens == []


# ---------------------------------------------------------------------------
# Injected-token falsification case
# ---------------------------------------------------------------------------


def test_scan_detects_injected_blocked_token(scan_root):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})

    report = guard.scan(root, blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path.endswith("leaky.py")
    assert match.line == 1
    assert match.hash_prefix == guard.sha256_hex(blocked_token)[: guard.HASH_PREFIX_LEN]


def test_scan_reports_correct_line_number(scan_root):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({"src/leaky.py": "clean line\n\nvalue = '%s'\n" % blocked_token})

    report = guard.scan(root, blocked)

    assert report.leaked is True
    assert report.matches[0].line == 3


def test_scan_clean_tree_reports_no_leak(scan_root):
    blocked = {guard.sha256_hex("ENT-042")}
    root = scan_root({"src/clean.py": "value = 'ENT-001'\n"})

    report = guard.scan(root, blocked)

    assert report.leaked is False
    assert report.matches == []


def test_scan_skips_binary_and_oversized_files(scan_root, monkeypatch):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({"assets/blob.png": blocked_token})

    report = guard.scan(root, blocked)

    assert report.leaked is False
    assert report.files_scanned == 0


def test_scan_skips_orchestrator_bookkeeping_dir(scan_root):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({".eneik/records/leak.py": "value = '%s'\n" % blocked_token})

    report = guard.scan(root, blocked)

    assert report.leaked is False


def test_scan_accepts_explicit_file_list(scan_root):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})

    report = guard.scan(root, blocked, files=[os.path.join(root, "src", "leaky.py")])

    assert report.leaked is True


# ---------------------------------------------------------------------------
# Report formatting never prints the blocked value
# ---------------------------------------------------------------------------


def test_format_report_never_contains_plaintext(scan_root):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})

    rendered = guard.format_report(guard.scan(root, blocked))

    assert blocked_token not in rendered
    assert "LEAK" in rendered
    assert "leaky.py:1" in rendered


def test_report_as_dict_never_contains_plaintext(scan_root):
    blocked_token = "ENT-042"
    blocked = {guard.sha256_hex(blocked_token)}
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})

    payload = json.dumps(guard.scan(root, blocked).as_dict())

    assert blocked_token not in payload


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(scan_root, registry_file, capsys):
    root = scan_root({"src/clean.py": "value = 'ENT-001'\n"})
    registry = registry_file([guard.sha256_hex("ENT-042")])

    code = guard.main(["--root", root, "--registry", registry])

    assert code == 0
    assert "result: CLEAN" in capsys.readouterr().out


def test_main_returns_one_on_leak(scan_root, registry_file, capsys):
    blocked_token = "ENT-042"
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})
    registry = registry_file([guard.sha256_hex(blocked_token)])

    code = guard.main(["--root", root, "--registry", registry])

    out = capsys.readouterr().out
    assert code == 1
    assert "LEAK DETECTED" in out
    assert blocked_token not in out


def test_main_returns_two_on_missing_registry(scan_root, tmp_path, capsys):
    root = scan_root({"src/clean.py": "value = 'ENT-001'\n"})

    code = guard.main(["--root", root, "--registry", str(tmp_path / "missing.json")])

    assert code == 2
    assert "entity_leak_guard" in capsys.readouterr().err


def test_main_returns_two_on_plaintext_registry(scan_root, registry_file, capsys):
    root = scan_root({"src/clean.py": "value = 'ENT-001'\n"})
    registry = registry_file(["Some Real Name"])

    code = guard.main(["--root", root, "--registry", registry])

    assert code == 2
    assert "entity_leak_guard" in capsys.readouterr().err


def test_main_quiet_suppresses_report_but_keeps_exit_code(scan_root, registry_file, capsys):
    blocked_token = "ENT-042"
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})
    registry = registry_file([guard.sha256_hex(blocked_token)])

    code = guard.main(["--root", root, "--registry", registry, "--quiet"])

    assert code == 1
    assert capsys.readouterr().out == ""


def test_main_json_output_is_valid_and_plaintext_free(scan_root, registry_file, capsys):
    blocked_token = "ENT-042"
    root = scan_root({"src/leaky.py": "value = '%s'\n" % blocked_token})
    registry = registry_file([guard.sha256_hex(blocked_token)])

    code = guard.main(["--root", root, "--registry", registry, "--json"])

    out = capsys.readouterr().out
    payload = json.loads(out)
    assert code == 1
    assert payload["leaked"] is True
    assert blocked_token not in out
