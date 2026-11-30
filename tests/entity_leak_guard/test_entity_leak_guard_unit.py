"""Unit tests for the pure hashing and matching logic of the blind leak guard.

Covers Acceptance Criterion 1: salted digest comparison, malformed-line
handling and exit-code mapping, including the injected-token falsification
case (a token that IS in the registry must produce a hit - a guard that can
never fail is not a guard).

All fixtures use fixed digests; nothing here depends on the clock or on a
random source, so every outcome is reproducible.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "scripts")))

import entity_leak_guard as guard  # noqa: E402


# A fixed, obviously-fake token used only inside the test process. It is never
# written to a committed artefact outside this test file, and the guard itself
# only ever sees its digest.
INJECTED_TOKEN = "zz-injected-falsification-token-zz"
INJECTED_DIGEST = guard.sha256_hex(INJECTED_TOKEN)


# ---------------------------------------------------------------------------
# Hashing helpers
# ---------------------------------------------------------------------------


def test_sha256_hex_is_lowercase_64_hex():
    digest = guard.sha256_hex("anything")
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_sha256_hex_is_deterministic():
    assert guard.sha256_hex("repeatable") == guard.sha256_hex("repeatable")


def test_sha256_hex_differs_for_different_input():
    assert guard.sha256_hex("a") != guard.sha256_hex("b")


def test_normalise_hash_strips_and_lowercases():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Registry loading: malformed-line handling
# ---------------------------------------------------------------------------


def _write_registry(tmp_path, payload):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps(payload), encoding="utf-8")
    return str(path)


def test_load_blocked_hashes_accepts_object_form(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": [INJECTED_DIGEST]})
    assert guard.load_blocked_hashes(path) == {INJECTED_DIGEST}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    path = _write_registry(tmp_path, [INJECTED_DIGEST])
    assert guard.load_blocked_hashes(path) == {INJECTED_DIGEST}


def test_load_blocked_hashes_normalises_entries(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": ["  " + INJECTED_DIGEST.upper() + "  "]})
    assert guard.load_blocked_hashes(path) == {INJECTED_DIGEST}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": ["Some Real Name"]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_short_hex(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": ["deadbeef"]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": [12345]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_non_list_blocked_hashes(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": "not-a-list"})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_wrong_top_level_type(tmp_path):
    path = _write_registry(tmp_path, 42)
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


# ---------------------------------------------------------------------------
# Candidate extraction and matching
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_tokens():
    assert "alpha" in list(guard.iter_candidate_tokens("alpha beta"))


def test_iter_candidate_tokens_yields_adjacent_pairs():
    assert "alpha beta" in list(guard.iter_candidate_tokens("alpha beta"))


def test_iter_candidate_tokens_ignores_one_char_runs():
    assert list(guard.iter_candidate_tokens("a b c")) == []


def test_scan_line_records_hit_for_injected_token():
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("prefix %s suffix" % INJECTED_TOKEN, {INJECTED_DIGEST}, "f.txt", 7, report)
    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "f.txt"
    assert match.line == 7
    assert match.hash_prefix == INJECTED_DIGEST[: guard.HASH_PREFIX_LEN]


def test_scan_line_records_no_hit_for_clean_line():
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("nothing to see here", {INJECTED_DIGEST}, "f.txt", 1, report)
    assert report.leaked is False
    assert report.matches == []


def test_scan_line_counts_compared_hashes():
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("alpha beta gamma", set(), "f.txt", 1, report)
    # three single tokens plus two adjacent pairs
    assert report.hashes_compared == 5


def test_match_as_dict_contains_no_plaintext():
    match = guard.Match(path="f.txt", line=3, hash_prefix=INJECTED_DIGEST[:12])
    rendered = json.dumps(match.as_dict())
    assert INJECTED_TOKEN not in rendered
    assert set(match.as_dict()) == {"path", "line", "hash_prefix"}


# ---------------------------------------------------------------------------
# File scanning and report rendering
# ---------------------------------------------------------------------------


def test_scan_file_detects_injected_token(tmp_path):
    target = tmp_path / "leaky.txt"
    target.write_text("line one\nline with %s inside\n" % INJECTED_TOKEN, encoding="utf-8")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
    assert report.leaked is True
    assert report.files_scanned == 1
    assert report.matches[0].line == 2


def test_scan_file_clean_tree_reports_clean(tmp_path):
    (tmp_path / "clean.txt").write_text("nothing here\n", encoding="utf-8")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
    assert report.leaked is False
    assert report.files_scanned == 1


def test_scan_skips_binary_extension(tmp_path):
    (tmp_path / "image.png").write_bytes(b"\x89PNG\r\n")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
    assert report.files_scanned == 0


def test_scan_skips_eneik_directory(tmp_path):
    hidden = tmp_path / ".eneik"
    hidden.mkdir()
    (hidden / "record.txt").write_text(INJECTED_TOKEN, encoding="utf-8")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
    assert report.files_scanned == 0
    assert report.leaked is False


def test_scan_accepts_explicit_file_list(tmp_path):
    target = tmp_path / "explicit.txt"
    target.write_text(INJECTED_TOKEN, encoding="utf-8")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST}, files=[str(target)])
    assert report.leaked is True


def test_format_report_never_prints_plaintext(tmp_path):
    target = tmp_path / "leaky.txt"
    target.write_text(INJECTED_TOKEN, encoding="utf-8")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
    rendered = guard.format_report(report)
    assert INJECTED_TOKEN not in rendered
    assert "LEAK" in rendered
    assert "leaky.txt" in rendered


def test_format_report_clean_has_no_leak_marker(tmp_path):
    (tmp_path / "clean.txt").write_text("ok\n", encoding="utf-8")
    report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
    rendered = guard.format_report(report)
    assert "LEAK" not in rendered
    assert "result: CLEAN" in rendered


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path, capsys):
    registry = _write_registry(tmp_path, {"blocked_hashes": [INJECTED_DIGEST]})
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.txt").write_text("nothing\n", encoding="utf-8")
    code = guard.main(["--root", str(root), "--registry", registry, "--quiet"])
    assert code == 0


def test_main_returns_one_on_leak(tmp_path):
    registry = _write_registry(tmp_path, {"blocked_hashes": [INJECTED_DIGEST]})
    root = tmp_path / "tree"
    root.mkdir()
    (root / "leaky.txt").write_text(INJECTED_TOKEN, encoding="utf-8")
    code = guard.main(["--root", str(root), "--registry", registry, "--quiet"])
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    code = guard.main([
        "--root", str(tmp_path),
        "--registry", str(tmp_path / "absent.json"),
        "--quiet",
    ])
    assert code == 2


def test_main_returns_two_on_plaintext_registry(tmp_path):
    registry = _write_registry(tmp_path, {"blocked_hashes": ["Some Real Name"]})
    code = guard.main(["--root", str(tmp_path), "--registry", registry, "--quiet"])
    assert code == 2


def test_main_json_output_contains_no_plaintext(tmp_path, capsys):
    registry = _write_registry(tmp_path, {"blocked_hashes": [INJECTED_DIGEST]})
    root = tmp_path / "tree"
    root.mkdir()
    (root / "leaky.txt").write_text(INJECTED_TOKEN, encoding="utf-8")
    guard.main(["--root", str(root), "--registry", registry, "--json"])
    captured = capsys.readouterr()
    assert INJECTED_TOKEN not in captured.out
    assert INJECTED_TOKEN not in captured.err
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
