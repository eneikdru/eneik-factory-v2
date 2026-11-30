"""Unit tests for the pure logic of the blind SHA-256 leak guard.

Covers Acceptance Criterion 1: salted digest comparison, malformed-line
handling and exit-code mapping, including the injected-token falsification
case (a token absent from the registry must NOT match).
"""

from __future__ import annotations

import json
import os

import pytest

import entity_leak_guard as guard
from conftest import BLOCKED_TOKEN, CLEAN_TOKEN, write_registry


# ---------------------------------------------------------------------------
# Hashing
# ---------------------------------------------------------------------------


def test_sha256_hex_is_deterministic_and_lowercase():
    first = guard.sha256_hex("abc")
    second = guard.sha256_hex("abc")
    assert first == second
    assert first == first.lower()
    assert len(first) == 64
    assert all(c in "0123456789abcdef" for c in first)


def test_sha256_hex_matches_known_vector():
    # SHA-256("abc") is a published test vector; this pins the algorithm.
    assert guard.sha256_hex("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )


def test_sha256_hex_distinguishes_tokens():
    assert guard.sha256_hex(BLOCKED_TOKEN) != guard.sha256_hex(CLEAN_TOKEN)


def test_normalise_hash_lowercases_and_strips():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_form(tmp_path, blocked_digest):
    path = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    assert guard.load_blocked_hashes(path) == {blocked_digest}


def test_load_blocked_hashes_accepts_bare_list(tmp_path, blocked_digest):
    path = str(tmp_path / "r.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump([blocked_digest], handle)
    assert guard.load_blocked_hashes(path) == {blocked_digest}


def test_load_blocked_hashes_normalises_case(tmp_path, blocked_digest):
    path = write_registry(str(tmp_path / "r.json"), [blocked_digest.upper()])
    assert guard.load_blocked_hashes(path) == {blocked_digest}


def test_load_blocked_hashes_missing_file_raises(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    # A plaintext name must never be accepted into the registry.
    path = write_registry(str(tmp_path / "r.json"), ["Some Real Name"])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_short_hex(tmp_path):
    path = write_registry(str(tmp_path / "r.json"), ["deadbeef"])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_non_list(tmp_path):
    path = str(tmp_path / "r.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": "not-a-list"}, handle)
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    path = str(tmp_path / "r.json")
    with open(path, "w", encoding="utf-8") as handle:
        handle.write("{not json")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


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


def test_iter_candidate_tokens_ignores_single_char_runs():
    tokens = list(guard.iter_candidate_tokens("a b c"))
    assert tokens == []


def test_iter_candidate_tokens_handles_empty_line():
    assert list(guard.iter_candidate_tokens("")) == []


# ---------------------------------------------------------------------------
# Line scanning: the falsification core
# ---------------------------------------------------------------------------


def test_scan_line_matches_blocked_token(blocked_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "prefix %s suffix" % BLOCKED_TOKEN,
        {blocked_digest},
        "f.txt",
        7,
        report,
    )
    assert report.leaked
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "f.txt"
    assert match.line == 7
    assert match.hash_prefix == blocked_digest[: guard.HASH_PREFIX_LEN]


def test_scan_line_does_not_match_injected_clean_token(blocked_digest):
    # Falsification: a token that is NOT in the registry must not match.
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "prefix %s suffix" % CLEAN_TOKEN,
        {blocked_digest},
        "f.txt",
        1,
        report,
    )
    assert not report.leaked
    assert report.matches == []
    assert report.hashes_compared > 0


def test_scan_line_never_records_plaintext(blocked_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(BLOCKED_TOKEN, {blocked_digest}, "f.txt", 1, report)
    serialised = json.dumps(report.as_dict())
    assert BLOCKED_TOKEN not in serialised


def test_scan_line_handles_malformed_line_without_raising(blocked_digest):
    # Malformed / binary-ish content must be tolerated, not crash the scan.
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("\x00\x01 \ufffd %s" % BLOCKED_TOKEN, {blocked_digest}, "f", 1, report)
    assert report.leaked


# ---------------------------------------------------------------------------
# Exit-code mapping (main)
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path, empty_registry_file, capsys):
    (tmp_path / "clean.txt").write_text("nothing to see\n", encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", empty_registry_file]
    )
    assert code == 0
    assert "CLEAN" in capsys.readouterr().out


def test_main_returns_one_on_leak(tmp_path, registry_file, capsys):
    (tmp_path / "leak.txt").write_text(
        "here: %s\n" % BLOCKED_TOKEN, encoding="utf-8"
    )
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file]
    )
    out = capsys.readouterr().out
    assert code == 1
    assert "LEAK DETECTED" in out
    assert BLOCKED_TOKEN not in out


def test_main_returns_two_on_missing_registry(tmp_path, capsys):
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(tmp_path / "absent.json")]
    )
    assert code == 2
    assert "entity_leak_guard" in capsys.readouterr().err


def test_main_json_output_has_no_plaintext(tmp_path, registry_file, capsys):
    (tmp_path / "leak.txt").write_text(BLOCKED_TOKEN, encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--json"]
    )
    out = capsys.readouterr().out
    assert code == 1
    payload = json.loads(out)
    assert payload["leaked"] is True
    assert BLOCKED_TOKEN not in out


def test_main_quiet_suppresses_output(tmp_path, registry_file, capsys):
    (tmp_path / "leak.txt").write_text(BLOCKED_TOKEN, encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--quiet"]
    )
    captured = capsys.readouterr()
    assert code == 1
    assert captured.out == ""
