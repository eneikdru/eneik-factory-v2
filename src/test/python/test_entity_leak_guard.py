"""Unit tests for the pure hashing and matching logic of the entity leak guard.

Covers the acceptance criteria for BARCAN-TAG-06:
  * salted digest comparison
  * malformed-line handling in the blocked-hash file
  * exit-code mapping
  * the injected-token falsification case

These tests import the guard module directly and never touch the network or the
filesystem outside pytest's tmp_path fixture.
"""

from __future__ import annotations

import hashlib
import importlib.util
import sys
from pathlib import Path

import pytest


GUARD_PATH = Path(__file__).resolve().parents[3] / "scripts" / "entity_leak_guard.py"


def _load_guard():
    """Load scripts/entity_leak_guard.py as a module without requiring a package."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None, f"cannot load guard at {GUARD_PATH}"
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic_for_same_salt_and_value():
    first = guard.salted_digest("ENT-042", "unit-test-salt")
    second = guard.salted_digest("ENT-042", "unit-test-salt")
    assert first == second
    assert len(first) == 64
    assert all(c in "0123456789abcdef" for c in first)


def test_salted_digest_differs_for_different_salts():
    a = guard.salted_digest("ENT-042", "salt-a")
    b = guard.salted_digest("ENT-042", "salt-b")
    assert a != b, "salt must participate in the digest"


def test_salted_digest_differs_for_different_values():
    a = guard.salted_digest("ENT-042", "unit-test-salt")
    b = guard.salted_digest("ENT-043", "unit-test-salt")
    assert a != b


def test_salted_digest_matches_reference_sha256():
    """Pin the exact construction so a silent algorithm change is caught."""
    expected = hashlib.sha256(b"unit-test-salt:ENT-042").hexdigest()
    assert guard.salted_digest("ENT-042", "unit-test-salt") == expected


def test_compare_digest_accepts_matching_hash():
    digest = guard.salted_digest("ENT-042", "unit-test-salt")
    assert guard.matches_blocked(digest, {digest}) is True


def test_compare_digest_rejects_non_matching_hash():
    digest = guard.salted_digest("ENT-042", "unit-test-salt")
    other = guard.salted_digest("ENT-043", "unit-test-salt")
    assert guard.matches_blocked(digest, {other}) is False


def test_compare_digest_is_case_insensitive_on_hex():
    digest = guard.salted_digest("ENT-042", "unit-test-salt")
    assert guard.matches_blocked(digest.upper(), {digest}) is True


# ---------------------------------------------------------------------------
# Malformed-line handling in the blocked-hash file
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_skips_blank_and_comment_lines(tmp_path: Path):
    path = tmp_path / "blocked_hashes.json"
    good = guard.salted_digest("ENT-042", "unit-test-salt")
    path.write_text(
        "\n".join(
            [
                "# comment line",
                "",
                f"{good}",
                "   ",
            ]
        ),
        encoding="utf-8",
    )
    loaded = guard.load_blocked_hashes(path)
    assert loaded == {good}


def test_load_blocked_hashes_rejects_malformed_digest(tmp_path: Path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text("not-a-hex-digest\n", encoding="utf-8")
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_wrong_length_digest(tmp_path: Path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text("deadbeef\n", encoding="utf-8")
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_missing_file_is_an_error(tmp_path: Path):
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.load_blocked_hashes(tmp_path / "does-not-exist.json")


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_scan_is_zero():
    assert guard.exit_code_for(guard.ScanOutcome(leaks=[])) == 0


def test_exit_code_leak_found_is_one():
    leak = guard.Leak(file="src/main/java/Foo.java", line=12, digest="a" * 64)
    assert guard.exit_code_for(guard.ScanOutcome(leaks=[leak])) == 1


def test_exit_code_malformed_config_is_two():
    assert guard.exit_code_for(guard.ScanOutcome(leaks=[], config_error="bad")) == 2


def test_exit_code_config_error_wins_over_leak():
    leak = guard.Leak(file="src/main/java/Foo.java", line=12, digest="a" * 64)
    outcome = guard.ScanOutcome(leaks=[leak], config_error="bad")
    assert guard.exit_code_for(outcome) == 2


# ---------------------------------------------------------------------------
# Injected-token falsification case
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(tmp_path: Path):
    """Actively try to break the guard: plant a blocked token and expect a hit."""
    salt = "unit-test-salt"
    blocked_value = "ENT-042"
    blocked = {guard.salted_digest(blocked_value, salt)}

    target = tmp_path / "src" / "main" / "java" / "Leaky.java"
    target.parent.mkdir(parents=True)
    target.write_text(
        "class Leaky {\n    String name = \"" + blocked_value + "\";\n}\n",
        encoding="utf-8",
    )

    outcome = guard.scan_paths([tmp_path], blocked, salt=salt)
    assert len(outcome.leaks) == 1
    assert outcome.leaks[0].file.endswith("Leaky.java")
    assert outcome.leaks[0].line == 2
    assert guard.exit_code_for(outcome) == 1


def test_injected_token_is_not_printed_in_report(tmp_path: Path):
    salt = "unit-test-salt"
    blocked_value = "ENT-042"
    blocked = {guard.salted_digest(blocked_value, salt)}

    target = tmp_path / "Leaky.java"
    target.write_text(f"String name = \"{blocked_value}\";\n", encoding="utf-8")

    outcome = guard.scan_paths([tmp_path], blocked, salt=salt)
    report = guard.render_report(outcome)
    assert blocked_value not in report
    assert "Leaky.java" in report
    assert ":1" in report


def test_clean_tree_produces_no_leaks(tmp_path: Path):
    salt = "unit-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    target = tmp_path / "Clean.java"
    target.write_text("class Clean {}\n", encoding="utf-8")

    outcome = guard.scan_paths([tmp_path], blocked, salt=salt)
    assert outcome.leaks == []
    assert guard.exit_code_for(outcome) == 0
