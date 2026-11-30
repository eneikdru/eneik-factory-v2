#!/usr/bin/env python3
"""Unit and integration tests for the blind SHA-256 entity leak guard.

Coverage map (BARCAN-TAG-06):
  * Unit: salted/digest comparison, malformed-line handling, exit-code mapping.
  * Falsification: an injected blocked token must be detected (Popper D008).
  * Integration: a fixture tree with a seeded blocked token produces a blocked
    outcome; a clean tree produces an allowed one.
  * Blindness: the report never contains the plaintext blocked value.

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


# A fixed, obviously synthetic token. It is not a real entity name; it exists
# only so the tests can prove detection works end to end.
SEEDED_TOKEN = "ZzqTestLeakToken"
CLEAN_TOKEN = "ZzqCleanToken"


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------


@pytest.fixture()
def seeded_digest() -> str:
    return guard.sha256_hex(SEEDED_TOKEN)


@pytest.fixture()
def registry_file(tmp_path, seeded_digest):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": [seeded_digest]}), encoding="utf-8"
    )
    return str(path)


@pytest.fixture()
def clean_registry_file(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": []}), encoding="utf-8")
    return str(path)


# ---------------------------------------------------------------------------
# Unit: hashing and digest comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    digest = guard.sha256_hex(SEEDED_TOKEN)
    assert digest == guard.sha256_hex(SEEDED_TOKEN)
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_sha256_hex_differs_for_different_inputs():
    assert guard.sha256_hex(SEEDED_TOKEN) != guard.sha256_hex(CLEAN_TOKEN)


def test_normalise_hash_lowercases_and_trims():
    digest = guard.sha256_hex(SEEDED_TOKEN)
    assert guard.normalise_hash("  " + digest.upper() + "\n") == digest


def test_scan_line_records_match_for_blocked_token(seeded_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "value = '%s'" % SEEDED_TOKEN,
        {seeded_digest},
        "fixture.py",
        7,
        report,
    )
    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "fixture.py"
    assert match.line == 7
    assert match.hash_prefix == seeded_digest[: guard.HASH_PREFIX_LEN]


def test_scan_line_ignores_clean_token(seeded_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "value = '%s'" % CLEAN_TOKEN,
        {seeded_digest},
        "fixture.py",
        1,
        report,
    )
    assert report.leaked is False
    assert report.matches == []
    assert report.hashes_compared > 0


def test_scan_line_matches_adjacent_token_pair(seeded_digest):
    """A blocked name containing a separator is matched via the token pair."""
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "%s %s" % (SEEDED_TOKEN, CLEAN_TOKEN),
        {seeded_digest},
        "fixture.py",
        1,
        report,
    )
    assert report.leaked is True


def test_iter_candidate_tokens_yields_singles_and_pairs():
    candidates = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in candidates
    assert "beta" in candidates
    assert "gamma" in candidates
    assert "alpha beta" in candidates
    assert "beta gamma" in candidates


def test_match_as_dict_has_no_plaintext(seeded_digest):
    match = guard.Match(
        path="fixture.py",
        line=3,
        hash_prefix=seeded_digest[: guard.HASH_PREFIX_LEN],
    )
    payload = match.as_dict()
    assert set(payload) == {"path", "line", "hash_prefix"}
    assert SEEDED_TOKEN not in json.dumps(payload)


# ---------------------------------------------------------------------------
# Unit: malformed-line and malformed-registry handling
# ---------------------------------------------------------------------------


def test_scan_line_handles_empty_line(seeded_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("", {seeded_digest}, "fixture.py", 1, report)
    assert report.leaked is False


def test_scan_line_handles_punctuation_only_line(seeded_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("{}[]()<>;:,.", {seeded_digest}, "fixture.py", 1, report)
    assert report.leaked is False


def test_scan_file_tolerates_undecodable_bytes(tmp_path, seeded_digest):
    path = tmp_path / "binaryish.txt"
    path.write_bytes(b"\xff\xfe\x00garbage\n")
    report = guard.ScanReport(registry_size=1)
    guard.scan_file(str(path), {seeded_digest}, report)
    assert report.files_scanned == 1


def test_scan_file_skips_oversized_file(tmp_path, seeded_digest, monkeypatch):
    path = tmp_path / "big.txt"
    path.write_text(SEEDED_TOKEN, encoding="utf-8")
    monkeypatch.setattr(guard, "MAX_FILE_BYTES", 1)
    report = guard.ScanReport(registry_size=1)
    guard.scan_file(str(path), {seeded_digest}, report)
    assert report.files_scanned == 0
    assert report.leaked is False


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": ["Real Person Name"]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_short_digest(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": ["abc123"]}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_non_hex_digest(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": ["z" * 64]}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text("not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_accepts_bare_list(tmp_path, seeded_digest):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps([seeded_digest]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {seeded_digest}


def test_load_blocked_hashes_normalises_case(tmp_path, seeded_digest):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": [seeded_digest.upper()]}), encoding="utf-8"
    )
    assert guard.load_blocked_hashes(str(path)) == {seeded_digest}


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_for_clean_tree(tmp_path, clean_registry_file, capsys):
    (tmp_path / "clean.py").write_text("x = 1\n", encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", clean_registry_file]
    )
    assert code == 0
    assert "result: CLEAN" in capsys.readouterr().out


def test_main_returns_one_for_leak(tmp_path, registry_file, capsys):
    (tmp_path / "leaky.py").write_text(
        "value = '%s'\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    code = guard.main(["--root", str(tmp_path), "--registry", registry_file])
    assert code == 1
    out = capsys.readouterr().out
    assert "LEAK DETECTED" in out
    assert SEEDED_TOKEN not in out


def test_main_returns_two_for_missing_registry(tmp_path, capsys):
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(tmp_path / "absent.json")]
    )
    assert code == 2
    assert "entity_leak_guard:" in capsys.readouterr().err


def test_main_quiet_suppresses_report_but_keeps_exit_code(
    tmp_path, registry_file, capsys
):
    (tmp_path / "leaky.py").write_text(
        "value = '%s'\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--quiet"]
    )
    assert code == 1
    assert capsys.readouterr().out == ""


def test_main_json_output_is_parseable_and_blind(
    tmp_path, registry_file, capsys
):
    (tmp_path / "leaky.py").write_text(
        "value = '%s'\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--json"]
    )
    assert code == 1
    out = capsys.readouterr().out
    payload = json.loads(out)
    assert payload["leaked"] is True
    assert payload["matches"]
    assert SEEDED_TOKEN not in out


# ---------------------------------------------------------------------------
# Integration: registry + audit gate over a fixture tree
# ---------------------------------------------------------------------------


def test_integration_seeded_blocked_token_blocks(tmp_path, registry_file):
    """A fixture branch containing a seeded blocked token is blocked."""
    fixture = tmp_path / "fixture_branch"
    fixture.mkdir()
    (fixture / "module.py").write_text(
        "# fixture\nvalue = '%s'\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    blocked = guard.load_blocked_hashes(registry_file)
    report = guard.scan(str(fixture), blocked)
    assert report.leaked is True
    assert report.matches[0].path.endswith("module.py")
    assert report.matches[0].line == 2


def test_integration_clean_branch_is_allowed(tmp_path, registry_file):
    """A clean fixture branch produces an allowed outcome."""
    fixture = tmp_path / "fixture_branch"
    fixture.mkdir()
    (fixture / "module.py").write_text(
        "# fixture\nvalue = '%s'\n" % CLEAN_TOKEN, encoding="utf-8"
    )
    blocked = guard.load_blocked_hashes(registry_file)
    report = guard.scan(str(fixture), blocked)
    assert report.leaked is False
    assert report.matches == []


def test_integration_skips_orchestrator_bookkeeping_dir(tmp_path, registry_file):
    """The orchestrator's own bookkeeping directory is never scanned."""
    fixture = tmp_path / "fixture_branch"
    (fixture / ".eneik").mkdir(parents=True)
    (fixture / ".eneik" / "record.py").write_text(
        "value = '%s'\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    blocked = guard.load_blocked_hashes(registry_file)
    report = guard.scan(str(fixture), blocked)
    assert report.leaked is False


def test_integration_report_names_file_and_line_without_value(
    tmp_path, registry_file
):
    """The operator sees the offending file and line, never the blocked value."""
    fixture = tmp_path / "fixture_branch"
    fixture.mkdir()
    offending = fixture / "offending.py"
    offending.write_text("a = 1\nb = '%s'\n" % SEEDED_TOKEN, encoding="utf-8")
    blocked = guard.load_blocked_hashes(registry_file)
    rendered = guard.format_report(guard.scan(str(fixture), blocked))
    assert "offending.py:2" in rendered
    assert SEEDED_TOKEN not in rendered


def test_integration_is_scannable_filters_binaries(tmp_path):
    assert guard.is_scannable(str(tmp_path / "a.py")) is True
    assert guard.is_scannable(str(tmp_path / "a.png")) is False
    assert guard.is_scannable(str(tmp_path / "Dockerfile")) is True
