#!/usr/bin/env python3
"""Unit tests for the pure hashing and matching logic of entity_leak_guard.

Run with::

    python3 -m pytest scripts/test_entity_leak_guard.py -q

These tests target the pure functions only (no filesystem walk, no
subprocess); the end-to-end behaviour is covered by
``EntityLeakGuardTest`` on the JVM side. Every test is a falsification
attempt: it names the concrete input that would break the zero-leak
guarantee if the guard regressed.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# ---------------------------------------------------------------------------
# Hashing
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_known_vector():
    # SHA-256("abc") is a published test vector; if this drifts, every
    # registry digest is silently wrong and the guard becomes a no-op.
    assert guard.sha256_hex("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )


def test_sha256_hex_is_lowercase_and_64_chars():
    digest = guard.sha256_hex("Zq7SyntheticLeakProbe")
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_normalise_hash_lowercases_and_strips():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def _write_registry(tmp_path, payload):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps(payload), encoding="utf-8")
    return str(path)


def test_load_blocked_hashes_accepts_object_form(tmp_path):
    digest = guard.sha256_hex("Zq7SyntheticLeakProbe")
    path = _write_registry(tmp_path, {"blocked_hashes": [digest]})
    assert guard.load_blocked_hashes(path) == {digest}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    digest = guard.sha256_hex("Zq7SyntheticLeakProbe")
    path = _write_registry(tmp_path, [digest])
    assert guard.load_blocked_hashes(path) == {digest}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    # A plaintext name smuggled into the registry would turn the guard itself
    # into the leak; it must be rejected, not silently accepted.
    path = _write_registry(tmp_path, {"blocked_hashes": ["Zq7SyntheticLeakProbe"]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_non_hex_digest(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": ["z" * 64]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_wrong_length(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": ["abc123"]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": [123]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_malformed_json(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_wrong_top_level_type(tmp_path):
    path = _write_registry(tmp_path, "just a string")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


# ---------------------------------------------------------------------------
# Candidate extraction and matching
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_tokens():
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha" in tokens
    assert "beta" in tokens


def test_iter_candidate_tokens_yields_adjacent_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_iter_candidate_tokens_ignores_single_characters():
    # The token regex requires at least two characters; a one-character run
    # must not be hashed (it would produce a huge number of false candidates).
    assert list(guard.iter_candidate_tokens("a b c")) == []


def test_scan_line_records_a_match_without_plaintext():
    blocked_name = "Zq7SyntheticLeakProbe"
    blocked = {guard.sha256_hex(blocked_name)}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line(
        "context: " + blocked_name + "\n",
        blocked,
        "some/file.txt",
        7,
        report,
    )

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "some/file.txt"
    assert match.line == 7
    assert len(match.hash_prefix) == guard.HASH_PREFIX_LEN
    # The Match object must not carry the plaintext anywhere.
    assert blocked_name not in json.dumps(match.as_dict())


def test_scan_line_clean_line_records_no_match():
    blocked = {guard.sha256_hex("Zq7SyntheticLeakProbe")}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("nothing to see here\n", blocked, "some/file.txt", 1, report)
    assert report.leaked is False
    assert report.matches == []


def test_scan_line_matches_multi_word_names_across_separators():
    blocked_name = "Zq7 Synthetic Probe"
    blocked = {guard.sha256_hex(blocked_name)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("prefix " + blocked_name + " suffix\n", blocked, "f", 1, report)
    assert report.leaked is True


def test_scan_line_counts_every_compared_hash():
    blocked = {guard.sha256_hex("Zq7SyntheticLeakProbe")}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("alpha beta gamma\n", blocked, "f", 1, report)
    # 3 single tokens + 2 adjacent pairs.
    assert report.hashes_compared == 5


# ---------------------------------------------------------------------------
# File discovery
# ---------------------------------------------------------------------------


def test_is_scannable_accepts_known_surfaces():
    assert guard.is_scannable("a/b/c.py") is True
    assert guard.is_scannable("a/b/c.java") is True
    assert guard.is_scannable("a/b/c.svelte") is True
    assert guard.is_scannable("a/b/c.yaml") is True
    assert guard.is_scannable("a/b/Dockerfile") is True


def test_is_scannable_rejects_binary_and_unknown():
    assert guard.is_scannable("a/b/c.png") is False
    assert guard.is_scannable("a/b/c.class") is False
    assert guard.is_scannable("a/b/c.unknownext") is False


def test_iter_scannable_files_skips_orchestrator_bookkeeping(tmp_path):
    (tmp_path / ".eneik").mkdir()
    (tmp_path / ".eneik" / "record.txt").write_text("x", encoding="utf-8")
    (tmp_path / "visible.txt").write_text("x", encoding="utf-8")

    found = [os.path.basename(p) for p in guard.iter_scannable_files(str(tmp_path))]
    assert "visible.txt" in found
    assert "record.txt" not in found


# ---------------------------------------------------------------------------
# Report formatting
# ---------------------------------------------------------------------------


def test_format_report_clean_contains_no_leak_lines():
    report = guard.ScanReport(files_scanned=3, hashes_compared=10, registry_size=1)
    text = guard.format_report(report)
    assert "result: CLEAN" in text
    assert "LEAK " not in text


def test_format_report_leak_names_path_and_line_only():
    report = guard.ScanReport(
        files_scanned=1,
        hashes_compared=1,
        registry_size=1,
        matches=[guard.Match(path="a/b.txt", line=4, hash_prefix="deadbeefcafe")],
    )
    text = guard.format_report(report)
    assert "LEAK a/b.txt:4" in text
    assert "hash_prefix=deadbeefcafe" in text
    assert "result: LEAK DETECTED" in text


# ---------------------------------------------------------------------------
# Exit-code mapping (main)
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path):
    registry = _write_registry(tmp_path, {"blocked_hashes": [guard.sha256_hex("Zq7SyntheticLeakProbe")]})
    (tmp_path / "clean.txt").write_text("all clear\n", encoding="utf-8")
    code = guard.main(["--root", str(tmp_path), "--registry", registry, "--quiet"])
    assert code == 0


def test_main_returns_one_on_leak(tmp_path):
    blocked_name = "Zq7SyntheticLeakProbe"
    registry = _write_registry(tmp_path, {"blocked_hashes": [guard.sha256_hex(blocked_name)]})
    (tmp_path / "leak.txt").write_text(blocked_name + "\n", encoding="utf-8")
    code = guard.main(["--root", str(tmp_path), "--registry", registry, "--quiet"])
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    (tmp_path / "clean.txt").write_text("all clear\n", encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(tmp_path / "absent.json"), "--quiet"]
    )
    assert code == 2


def test_main_returns_two_on_malformed_registry(tmp_path):
    registry = _write_registry(tmp_path, {"blocked_hashes": ["not-a-digest"]})
    (tmp_path / "clean.txt").write_text("all clear\n", encoding="utf-8")
    code = guard.main(["--root", str(tmp_path), "--registry", registry, "--quiet"])
    assert code == 2


def test_main_json_output_never_contains_plaintext(tmp_path, capsys):
    blocked_name = "Zq7SyntheticLeakProbe"
    registry = _write_registry(tmp_path, {"blocked_hashes": [guard.sha256_hex(blocked_name)]})
    (tmp_path / "leak.txt").write_text(blocked_name + "\n", encoding="utf-8")

    code = guard.main(["--root", str(tmp_path), "--registry", registry, "--json"])
    captured = capsys.readouterr()

    assert code == 1
    assert blocked_name not in captured.out
    assert blocked_name not in captured.err
    assert "hash_prefix" in captured.out
