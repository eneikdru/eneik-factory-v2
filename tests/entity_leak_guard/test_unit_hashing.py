"""Unit tests for the pure hashing and matching logic of the leak guard.

Covers Acceptance Criterion 1: salted digest comparison, malformed-line
handling and exit-code mapping, including the injected-token falsification
case (Popper D008: the suite must actively try to break the guard).
"""

from __future__ import annotations

import json

import pytest

import entity_leak_guard as guard

from conftest import INJECTED_TOKEN, TEST_SALT, salted_digest, write_registry


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_salted_digest() -> None:
    assert guard.sha256_hex(TEST_SALT + INJECTED_TOKEN) == salted_digest(INJECTED_TOKEN)


def test_unsalted_digest_does_not_match_salted_registry() -> None:
    """A guard that forgot the salt must not silently pass."""

    unsalted = guard.sha256_hex(INJECTED_TOKEN)
    assert unsalted != salted_digest(INJECTED_TOKEN)


def test_normalise_hash_lowercases_and_strips() -> None:
    digest = salted_digest(INJECTED_TOKEN)
    assert guard.normalise_hash("  " + digest.upper() + "\n") == digest


def test_load_blocked_hashes_accepts_object_form(tmp_path) -> None:
    path = write_registry(tmp_path / "r.json", [salted_digest(INJECTED_TOKEN)])
    loaded = guard.load_blocked_hashes(str(path))
    assert loaded == {salted_digest(INJECTED_TOKEN)}


def test_load_blocked_hashes_accepts_bare_list(tmp_path) -> None:
    path = tmp_path / "r.json"
    path.write_text(json.dumps([salted_digest(INJECTED_TOKEN)]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {salted_digest(INJECTED_TOKEN)}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path) -> None:
    """A registry containing a plaintext name must be refused, not loaded."""

    path = write_registry(tmp_path / "r.json", ["Some Real Name"])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_missing_file(tmp_path) -> None:
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_non_list_payload(tmp_path) -> None:
    path = tmp_path / "r.json"
    path.write_text(json.dumps({"blocked_hashes": "not-a-list"}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


# ---------------------------------------------------------------------------
# Candidate extraction and matching
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_and_adjacent_pairs() -> None:
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_scan_line_records_match_without_plaintext() -> None:
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line(
        "prefix " + INJECTED_TOKEN + " suffix",
        blocked,
        "sample.txt",
        7,
        report,
    )
    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "sample.txt"
    assert match.line == 7
    assert match.hash_prefix == salted_digest(INJECTED_TOKEN)[: guard.HASH_PREFIX_LEN]
    # The match object must never carry the plaintext value.
    assert INJECTED_TOKEN not in json.dumps(match.as_dict())


def test_scan_line_clean_line_records_nothing() -> None:
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("nothing to see here", blocked, "sample.txt", 1, report)
    assert report.leaked is False
    assert report.matches == []


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_end_to_end_in_scan(tmp_path) -> None:
    """Falsification case: seed a token, plant it, demand a hit."""

    target = tmp_path / "planted.py"
    target.write_text("value = '%s'\n" % INJECTED_TOKEN, encoding="utf-8")
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)
    assert report.leaked is True
    assert any(m.path.endswith("planted.py") for m in report.matches)


def test_injected_token_absent_from_clean_tree(tmp_path) -> None:
    target = tmp_path / "clean.py"
    target.write_text("value = 'harmless'\n", encoding="utf-8")
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)
    assert report.leaked is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_scan_file_tolerates_invalid_utf8(tmp_path) -> None:
    target = tmp_path / "binaryish.txt"
    target.write_bytes(b"ok line\n\xff\xfe broken bytes\n")
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_file(str(target), blocked, report)
    assert report.files_scanned == 1
    assert report.leaked is False


def test_scan_file_skips_oversized_file(tmp_path, monkeypatch) -> None:
    target = tmp_path / "big.txt"
    target.write_text("x" * 32, encoding="utf-8")
    monkeypatch.setattr(guard, "MAX_FILE_BYTES", 8)
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_file(str(target), blocked, report)
    assert report.files_scanned == 0


def test_scan_file_missing_path_is_ignored(tmp_path) -> None:
    blocked = {salted_digest(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_file(str(tmp_path / "absent.txt"), blocked, report)
    assert report.files_scanned == 0


def test_is_scannable_rejects_binary_and_accepts_known_basename(tmp_path) -> None:
    assert guard.is_scannable(str(tmp_path / "image.png")) is False
    assert guard.is_scannable(str(tmp_path / "Dockerfile")) is True
    assert guard.is_scannable(str(tmp_path / "module.py")) is True


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path, clean_registry_file) -> None:
    (tmp_path / "clean.py").write_text("value = 'harmless'\n", encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(clean_registry_file), "--quiet"]
    )
    assert code == 0


def test_main_returns_one_on_leak(tmp_path, registry_file) -> None:
    (tmp_path / "planted.py").write_text("value = '%s'\n" % INJECTED_TOKEN, encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(registry_file), "--quiet"]
    )
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path) -> None:
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(tmp_path / "absent.json"), "--quiet"]
    )
    assert code == 2


def test_main_returns_two_on_plaintext_registry(tmp_path) -> None:
    path = write_registry(tmp_path / "r.json", ["Some Real Name"])
    code = guard.main(["--root", str(tmp_path), "--registry", str(path), "--quiet"])
    assert code == 2


def test_format_report_never_contains_plaintext(tmp_path, registry_file) -> None:
    (tmp_path / "planted.py").write_text("value = '%s'\n" % INJECTED_TOKEN, encoding="utf-8")
    blocked = guard.load_blocked_hashes(str(registry_file))
    report = guard.scan(str(tmp_path), blocked)
    rendered = guard.format_report(report)
    assert "LEAK" in rendered
    assert INJECTED_TOKEN not in rendered
