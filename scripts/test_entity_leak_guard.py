#!/usr/bin/env python3
"""Unit tests for the blind SHA-256 entity leak guard.

Covers the pure hashing/matching logic, malformed-line handling, exit-code
mapping and the injected-token falsification case (BARCAN-TAG-06).

Run with:
    python -m pytest scripts/test_entity_leak_guard.py -q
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
def blocked_token() -> str:
    """A synthetic token used only inside this test module."""

    return "ZzqFalsifyToken"


@pytest.fixture()
def blocked_digest(blocked_token: str) -> str:
    return guard.sha256_hex(blocked_token)


@pytest.fixture()
def registry_file(tmp_path, blocked_digest):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": [blocked_digest]}), encoding="utf-8"
    )
    return str(path)


# ---------------------------------------------------------------------------
# Pure hashing helpers
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    assert guard.sha256_hex("abc") == guard.sha256_hex("abc")
    digest = guard.sha256_hex("abc")
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_sha256_hex_differs_for_different_inputs():
    assert guard.sha256_hex("alpha") != guard.sha256_hex("beta")


def test_normalise_hash_strips_and_lowercases():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_form(registry_file, blocked_digest):
    assert guard.load_blocked_hashes(registry_file) == {blocked_digest}


def test_load_blocked_hashes_accepts_bare_list(tmp_path, blocked_digest):
    path = tmp_path / "list.json"
    path.write_text(json.dumps([blocked_digest]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {blocked_digest}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    path = tmp_path / "plain.json"
    path.write_text(
        json.dumps({"blocked_hashes": ["Some Real Name"]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_malformed_json(tmp_path):
    path = tmp_path / "broken.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_non_list_payload(tmp_path):
    path = tmp_path / "scalar.json"
    path.write_text(json.dumps(42), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


# ---------------------------------------------------------------------------
# Candidate extraction and matching
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_and_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "gamma" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_scan_line_detects_injected_token(blocked_token, blocked_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "prefix %s suffix" % blocked_token,
        {blocked_digest},
        "sample.txt",
        7,
        report,
    )
    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "sample.txt"
    assert match.line == 7
    assert match.hash_prefix == blocked_digest[: guard.HASH_PREFIX_LEN]


def test_scan_line_clean_line_produces_no_match(blocked_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "nothing interesting here", {blocked_digest}, "sample.txt", 1, report
    )
    assert report.leaked is False
    assert report.matches == []
    assert report.hashes_compared > 0


def test_scan_line_never_records_plaintext(blocked_token, blocked_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "prefix %s suffix" % blocked_token,
        {blocked_digest},
        "sample.txt",
        1,
        report,
    )
    rendered = guard.format_report(report)
    assert blocked_token not in rendered
    assert blocked_digest[: guard.HASH_PREFIX_LEN] in rendered


# ---------------------------------------------------------------------------
# File scanning and malformed-line handling
# ---------------------------------------------------------------------------


def test_scan_file_detects_token_on_correct_line(tmp_path, blocked_token, blocked_digest):
    target = tmp_path / "leak.txt"
    target.write_text(
        "clean line one\nclean line two\n%s\n" % blocked_token, encoding="utf-8"
    )
    report = guard.scan(str(tmp_path), {blocked_digest})
    assert report.leaked is True
    assert report.files_scanned == 1
    assert report.matches[0].line == 3


def test_scan_file_handles_malformed_utf8(tmp_path, blocked_digest):
    target = tmp_path / "binaryish.txt"
    target.write_bytes(b"clean\n\xff\xfe broken bytes\n")
    report = guard.scan(str(tmp_path), {blocked_digest})
    assert report.leaked is False
    assert report.files_scanned == 1


def test_scan_skips_binary_extensions(tmp_path, blocked_token, blocked_digest):
    target = tmp_path / "image.png"
    target.write_text(blocked_token, encoding="utf-8")
    report = guard.scan(str(tmp_path), {blocked_digest})
    assert report.leaked is False
    assert report.files_scanned == 0


def test_scan_skips_eneik_directory(tmp_path, blocked_token, blocked_digest):
    hidden = tmp_path / ".eneik"
    hidden.mkdir()
    (hidden / "record.txt").write_text(blocked_token, encoding="utf-8")
    report = guard.scan(str(tmp_path), {blocked_digest})
    assert report.leaked is False


def test_scan_accepts_explicit_file_list(tmp_path, blocked_token, blocked_digest):
    target = tmp_path / "explicit.txt"
    target.write_text(blocked_token, encoding="utf-8")
    report = guard.scan(str(tmp_path), {blocked_digest}, files=[str(target)])
    assert report.leaked is True


# ---------------------------------------------------------------------------
# Report rendering
# ---------------------------------------------------------------------------


def test_format_report_clean():
    report = guard.ScanReport(files_scanned=2, hashes_compared=10, registry_size=1)
    rendered = guard.format_report(report)
    assert "result: CLEAN" in rendered
    assert "LEAK" not in rendered


def test_format_report_leak_includes_path_and_line(blocked_token, blocked_digest):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(blocked_token, {blocked_digest}, "src/x.txt", 42, report)
    rendered = guard.format_report(report)
    assert "src/x.txt:42" in rendered
    assert "LEAK DETECTED" in rendered
    assert blocked_token not in rendered


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path, registry_file):
    (tmp_path / "clean.txt").write_text("all good\n", encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--quiet"]
    )
    assert code == 0


def test_main_returns_one_on_leak(tmp_path, registry_file, blocked_token):
    (tmp_path / "leak.txt").write_text(blocked_token, encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--quiet"]
    )
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    code = guard.main(
        [
            "--root",
            str(tmp_path),
            "--registry",
            str(tmp_path / "absent.json"),
            "--quiet",
        ]
    )
    assert code == 2


def test_main_json_output_is_parseable(tmp_path, registry_file, blocked_token, capsys):
    (tmp_path / "leak.txt").write_text(blocked_token, encoding="utf-8")
    code = guard.main(
        ["--root", str(tmp_path), "--registry", registry_file, "--json"]
    )
    assert code == 1
    payload = json.loads(capsys.readouterr().out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["path"].endswith("leak.txt")
    assert blocked_token not in json.dumps(payload)
