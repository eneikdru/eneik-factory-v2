#!/usr/bin/env python3
"""Unit tests for the blind SHA-256 entity leak guard.

Covers the Acceptance Criteria for the QA slice:
  * salted digest comparison (a digest present in the registry is matched,
    a digest absent from it is not);
  * malformed-line handling (non-UTF-8 bytes, oversized files, empty lines);
  * exit-code mapping (0 clean, 1 leak, 2 usage/config error);
  * the injected-token falsification case: a token deliberately planted in a
    scanned file is detected, and the report never prints its plaintext.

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
# Helpers
# ---------------------------------------------------------------------------


def write_registry(path, digests):
    """Write a blocked-hash registry containing exactly ``digests``."""

    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


def write_file(path, content, encoding="utf-8"):
    """Write ``content`` to ``path``, creating parent directories."""

    os.makedirs(os.path.dirname(path), exist_ok=True)
    if isinstance(content, bytes):
        with open(path, "wb") as handle:
            handle.write(content)
    else:
        with open(path, "w", encoding=encoding) as handle:
            handle.write(content)


# ---------------------------------------------------------------------------
# Pure hashing logic
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    digest = guard.sha256_hex("ENT-001")
    assert digest == guard.sha256_hex("ENT-001")
    assert digest == digest.lower()
    assert len(digest) == 64


def test_sha256_hex_differs_for_different_inputs():
    assert guard.sha256_hex("ENT-001") != guard.sha256_hex("ENT-002")


def test_normalise_hash_strips_and_lowercases():
    raw = "  " + "A" * 64 + "  "
    assert guard.normalise_hash(raw) == "a" * 64


def test_candidate_tokens_include_single_and_adjacent_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "gamma" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_candidate_tokens_ignore_short_fragments():
    # Single characters are below the 2-character minimum and must not be
    # hashed, otherwise every line would produce noise candidates.
    assert list(guard.iter_candidate_tokens("a b c")) == []


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_scan_matches_a_blocked_digest(tmp_path):
    blocked_value = "BlockedEntityName"
    digest = guard.sha256_hex(blocked_value)
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [digest])

    target = tmp_path / "src" / "Example.java"
    write_file(str(target), "class Example { String s = \"%s\"; }\n" % blocked_value)

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path / "src"), loaded)

    assert report.leaked is True
    assert len(report.matches) == 1
    assert report.matches[0].line == 1
    assert report.matches[0].hash_prefix == digest[: guard.HASH_PREFIX_LEN]


def test_scan_does_not_match_an_unblocked_value(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [guard.sha256_hex("SomeOtherName")])

    target = tmp_path / "src" / "Example.java"
    write_file(str(target), "class Example {}\n")

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path / "src"), loaded)

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned == 1


def test_scan_matches_multi_token_blocked_name(tmp_path):
    blocked_value = "First Second"
    digest = guard.sha256_hex(blocked_value)
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [digest])

    target = tmp_path / "notes.md"
    write_file(str(target), "prefix First Second suffix\n")

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path), loaded)

    assert report.leaked is True
    assert report.matches[0].line == 1


def test_report_never_contains_plaintext(tmp_path):
    blocked_value = "SecretEntityName"
    digest = guard.sha256_hex(blocked_value)
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [digest])

    target = tmp_path / "leak.py"
    write_file(str(target), "value = \"%s\"\n" % blocked_value)

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path), loaded)
    rendered = guard.format_report(report)
    as_json = json.dumps(report.as_dict())

    assert blocked_value not in rendered
    assert blocked_value not in as_json
    assert digest[: guard.HASH_PREFIX_LEN] in rendered


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_scan_tolerates_non_utf8_bytes(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [guard.sha256_hex("BlockedEntityName")])

    target = tmp_path / "binaryish.txt"
    write_file(str(target), b"\xff\xfe invalid utf-8 \x80\x81\n")

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path), loaded)

    # The scan must complete deterministically rather than raising.
    assert report.leaked is False
    assert report.files_scanned == 1


def test_scan_skips_oversized_files(tmp_path, monkeypatch):
    monkeypatch.setattr(guard, "MAX_FILE_BYTES", 8)
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [guard.sha256_hex("BlockedEntityName")])

    target = tmp_path / "big.txt"
    write_file(str(target), "BlockedEntityName padded to exceed the limit\n")

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path), loaded)

    assert report.files_scanned == 0
    assert report.leaked is False


def test_scan_handles_empty_lines(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [guard.sha256_hex("BlockedEntityName")])

    target = tmp_path / "empty.txt"
    write_file(str(target), "\n\n\n")

    loaded = guard.load_blocked_hashes(str(registry))
    report = guard.scan(str(tmp_path), loaded)

    assert report.leaked is False
    assert report.files_scanned == 1


# ---------------------------------------------------------------------------
# Registry validation (config errors)
# ---------------------------------------------------------------------------


def test_load_rejects_missing_registry(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_rejects_plaintext_entry(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), ["NotAHash"])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_rejects_non_string_entry(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    with open(str(registry), "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [123]}, handle)
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_accepts_bare_list(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    digest = guard.sha256_hex("BlockedEntityName")
    with open(str(registry), "w", encoding="utf-8") as handle:
        json.dump([digest], handle)
    assert guard.load_blocked_hashes(str(registry)) == {digest}


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_scan(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [guard.sha256_hex("SomeOtherName")])
    write_file(str(tmp_path / "clean.txt"), "nothing to see here\n")

    code = guard.main([
        "--root", str(tmp_path),
        "--registry", str(registry),
        "--quiet",
    ])
    assert code == 0


def test_main_returns_one_on_leak(tmp_path):
    blocked_value = "BlockedEntityName"
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [guard.sha256_hex(blocked_value)])
    write_file(str(tmp_path / "leak.txt"), "%s\n" % blocked_value)

    code = guard.main([
        "--root", str(tmp_path),
        "--registry", str(registry),
        "--quiet",
    ])
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    write_file(str(tmp_path / "clean.txt"), "nothing\n")
    code = guard.main([
        "--root", str(tmp_path),
        "--registry", str(tmp_path / "absent.json"),
        "--quiet",
    ])
    assert code == 2


def test_main_returns_two_on_malformed_registry(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), ["NotAHash"])
    write_file(str(tmp_path / "clean.txt"), "nothing\n")

    code = guard.main([
        "--root", str(tmp_path),
        "--registry", str(registry),
        "--quiet",
    ])
    assert code == 2


# ---------------------------------------------------------------------------
# Falsification: injected token
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_and_not_printed(tmp_path, capsys):
    """Popper D008: actively plant a leak and prove the guard catches it.

    The plaintext is generated inside the test, hashed, and placed in a
    temporary registry. The guard must report the leak (exit 1) and the
    captured output must not contain the plaintext value.
    """

    injected = "InjectedLeakToken"
    digest = guard.sha256_hex(injected)
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [digest])

    target = tmp_path / "src" / "Injected.java"
    write_file(str(target), "// %s\n" % injected)

    code = guard.main([
        "--root", str(tmp_path / "src"),
        "--registry", str(registry),
    ])

    captured = capsys.readouterr()
    assert code == 1
    assert injected not in captured.out
    assert injected not in captured.err
    assert "LEAK" in captured.out
    assert digest[: guard.HASH_PREFIX_LEN] in captured.out


def test_injected_token_json_output_is_blind(tmp_path, capsys):
    injected = "InjectedLeakToken"
    digest = guard.sha256_hex(injected)
    registry = tmp_path / "blocked_hashes.json"
    write_registry(str(registry), [digest])

    target = tmp_path / "src" / "Injected.java"
    write_file(str(target), "// %s\n" % injected)

    code = guard.main([
        "--root", str(tmp_path / "src"),
        "--registry", str(registry),
        "--json",
    ])

    captured = capsys.readouterr()
    assert code == 1
    assert injected not in captured.out
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["hash_prefix"] == digest[: guard.HASH_PREFIX_LEN]
