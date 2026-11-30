#!/usr/bin/env python3
"""Unit tests for the blind SHA-256 entity leak guard.

Verification command:
    python3 -m pytest scripts/test_entity_leak_guard.py -q

Coverage map (BARCAN-TAG-06 acceptance criteria):
  * salted digest comparison      -> TestHashing, TestScanLine
  * malformed-line handling       -> TestRegistryLoading, TestScanFile
  * exit-code mapping             -> TestMainExitCodes
  * injected-token falsification  -> TestFalsification

All tests are deterministic: fixed digests, fixed fixtures, no clock, no
randomness, no network. A flaky result here is a defect, not a tolerance.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A fixed, obviously-fake token used only inside tests. Its digest is computed
# at import time so the test never hard-codes a real blocked name.
INJECTED_TOKEN = "ZzInjectedFalsificationToken9"
INJECTED_DIGEST = guard.sha256_hex(INJECTED_TOKEN)

CLEAN_TOKEN = "OrdinaryIdentifier"


def write_registry(tmp_path, digests):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8")
    return str(path)


# ---------------------------------------------------------------------------
# Hashing helpers
# ---------------------------------------------------------------------------


class TestHashing:
    def test_sha256_hex_is_lowercase_64_hex(self):
        digest = guard.sha256_hex("anything")
        assert len(digest) == 64
        assert digest == digest.lower()
        assert all(c in "0123456789abcdef" for c in digest)

    def test_sha256_hex_is_deterministic(self):
        assert guard.sha256_hex(INJECTED_TOKEN) == INJECTED_DIGEST

    def test_sha256_hex_distinguishes_inputs(self):
        assert guard.sha256_hex("a") != guard.sha256_hex("b")

    def test_normalise_hash_lowercases_and_strips(self):
        assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Registry loading: malformed input must be rejected, never silently accepted
# ---------------------------------------------------------------------------


class TestRegistryLoading:
    def test_loads_object_form(self, tmp_path):
        path = write_registry(tmp_path, [INJECTED_DIGEST])
        assert guard.load_blocked_hashes(path) == {INJECTED_DIGEST}

    def test_loads_bare_list_form(self, tmp_path):
        path = tmp_path / "list.json"
        path.write_text(json.dumps([INJECTED_DIGEST]), encoding="utf-8")
        assert guard.load_blocked_hashes(str(path)) == {INJECTED_DIGEST}

    def test_missing_registry_raises(self, tmp_path):
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(tmp_path / "absent.json"))

    def test_unreadable_json_raises(self, tmp_path):
        path = tmp_path / "broken.json"
        path.write_text("{not json", encoding="utf-8")
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(path))

    def test_plaintext_entry_is_rejected(self, tmp_path):
        path = write_registry(tmp_path, ["Some Real Name"])
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_short_hex_entry_is_rejected(self, tmp_path):
        path = write_registry(tmp_path, ["deadbeef"])
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_non_string_entry_is_rejected(self, tmp_path):
        path = tmp_path / "bad.json"
        path.write_text(json.dumps({"blocked_hashes": [123]}), encoding="utf-8")
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(path))

    def test_non_list_blocked_hashes_is_rejected(self, tmp_path):
        path = tmp_path / "bad.json"
        path.write_text(json.dumps({"blocked_hashes": "nope"}), encoding="utf-8")
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(path))

    def test_scalar_payload_is_rejected(self, tmp_path):
        path = tmp_path / "bad.json"
        path.write_text(json.dumps(42), encoding="utf-8")
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(path))


# ---------------------------------------------------------------------------
# Candidate extraction and line scanning
# ---------------------------------------------------------------------------


class TestCandidateTokens:
    def test_single_tokens_are_yielded(self):
        assert "alpha" in list(guard.iter_candidate_tokens("alpha beta"))

    def test_adjacent_pairs_are_yielded(self):
        assert "alpha beta" in list(guard.iter_candidate_tokens("alpha beta"))

    def test_short_fragments_are_ignored(self):
        assert list(guard.iter_candidate_tokens("a b c")) == []


class TestScanLine:
    def test_clean_line_records_no_match(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line("int x = 1;", {INJECTED_DIGEST}, "f.java", 1, report)
        assert report.matches == []
        assert report.hashes_compared > 0

    def test_blocked_token_records_match_with_hash_prefix_only(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "value = %s" % INJECTED_TOKEN, {INJECTED_DIGEST}, "f.py", 7, report
        )
        assert len(report.matches) == 1
        match = report.matches[0]
        assert match.path == "f.py"
        assert match.line == 7
        assert match.hash_prefix == INJECTED_DIGEST[: guard.HASH_PREFIX_LEN]
        assert INJECTED_TOKEN not in json.dumps(match.as_dict())

    def test_malformed_line_does_not_raise(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line("\x00\ufffd !!! ---", {INJECTED_DIGEST}, "f.txt", 1, report)
        assert report.matches == []


# ---------------------------------------------------------------------------
# File scanning: malformed bytes must not crash the walk
# ---------------------------------------------------------------------------


class TestScanFile:
    def test_binary_garbage_is_tolerated(self, tmp_path):
        path = tmp_path / "garbage.txt"
        path.write_bytes(b"\xff\xfe\x00\x01 not utf-8 \x80\x81")
        report = guard.ScanReport(registry_size=1)
        guard.scan_file(str(path), {INJECTED_DIGEST}, report)
        assert report.matches == []

    def test_missing_file_is_tolerated(self, tmp_path):
        report = guard.ScanReport(registry_size=1)
        guard.scan_file(str(tmp_path / "absent.txt"), {INJECTED_DIGEST}, report)
        assert report.matches == []

    def test_oversized_file_is_skipped(self, tmp_path, monkeypatch):
        path = tmp_path / "big.txt"
        path.write_text(INJECTED_TOKEN, encoding="utf-8")
        monkeypatch.setattr(guard, "MAX_FILE_BYTES", 1)
        report = guard.ScanReport(registry_size=1)
        guard.scan_file(str(path), {INJECTED_DIGEST}, report)
        assert report.matches == []


# ---------------------------------------------------------------------------
# Falsification: actively try to make the guard miss a real leak
# ---------------------------------------------------------------------------


class TestFalsification:
    def test_injected_token_in_tree_is_detected(self, tmp_path):
        target = tmp_path / "src"
        target.mkdir()
        (target / "leak.py").write_text(
            "x = 1\ny = '%s'\n" % INJECTED_TOKEN, encoding="utf-8"
        )
        report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
        assert report.leaked is True
        assert len(report.matches) == 1
        assert report.matches[0].line == 2

    def test_clean_tree_is_reported_clean(self, tmp_path):
        target = tmp_path / "src"
        target.mkdir()
        (target / "clean.py").write_text(
            "x = '%s'\n" % CLEAN_TOKEN, encoding="utf-8"
        )
        report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
        assert report.leaked is False

    def test_report_never_contains_plaintext(self, tmp_path):
        target = tmp_path / "src"
        target.mkdir()
        (target / "leak.py").write_text(INJECTED_TOKEN, encoding="utf-8")
        report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
        rendered = guard.format_report(report)
        assert INJECTED_TOKEN not in rendered
        assert "LEAK" in rendered

    def test_skipped_directories_are_not_walked(self, tmp_path):
        hidden = tmp_path / ".eneik"
        hidden.mkdir()
        (hidden / "leak.py").write_text(INJECTED_TOKEN, encoding="utf-8")
        report = guard.scan(str(tmp_path), {INJECTED_DIGEST})
        assert report.leaked is False


# ---------------------------------------------------------------------------
# Exit-code mapping: 0 clean, 1 leak, 2 config error
# ---------------------------------------------------------------------------


class TestMainExitCodes:
    def test_clean_scan_exits_zero(self, tmp_path, capsys):
        registry = write_registry(tmp_path, [INJECTED_DIGEST])
        target = tmp_path / "src"
        target.mkdir()
        (target / "clean.py").write_text(CLEAN_TOKEN, encoding="utf-8")
        code = guard.main(
            ["--root", str(target), "--registry", registry, "--quiet"]
        )
        assert code == 0

    def test_leak_scan_exits_one(self, tmp_path):
        registry = write_registry(tmp_path, [INJECTED_DIGEST])
        target = tmp_path / "src"
        target.mkdir()
        (target / "leak.py").write_text(INJECTED_TOKEN, encoding="utf-8")
        code = guard.main(
            ["--root", str(target), "--registry", registry, "--quiet"]
        )
        assert code == 1

    def test_missing_registry_exits_two(self, tmp_path, capsys):
        target = tmp_path / "src"
        target.mkdir()
        code = guard.main(
            [
                "--root",
                str(target),
                "--registry",
                str(tmp_path / "absent.json"),
                "--quiet",
            ]
        )
        assert code == 2
        assert "entity_leak_guard" in capsys.readouterr().err

    def test_json_output_is_parseable(self, tmp_path, capsys):
        registry = write_registry(tmp_path, [INJECTED_DIGEST])
        target = tmp_path / "src"
        target.mkdir()
        (target / "leak.py").write_text(INJECTED_TOKEN, encoding="utf-8")
        code = guard.main(
            ["--root", str(target), "--registry", registry, "--json"]
        )
        assert code == 1
        payload = json.loads(capsys.readouterr().out)
        assert payload["leaked"] is True
        assert payload["matches"][0]["line"] == 1
        assert INJECTED_TOKEN not in json.dumps(payload)
