"""Unit tests for the pure hashing/matching logic in scripts/entity_leak_guard.py.

BARCAN-TAG-06: these tests actively try to falsify the guard rather than
confirm it. Every nondeterministic input (salt, token set) is injected so the
outcome is reproducible.
"""

from __future__ import annotations

import hashlib
import importlib.util
import sys
from pathlib import Path

import pytest


GUARD_PATH = Path(__file__).resolve().parents[1] / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    """Load the guard module by path (it is a script, not an installed package)."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None, f"cannot load {GUARD_PATH}"
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


FIXED_SALT = "unit-test-salt-0001"


def _digest(token: str, salt: str = FIXED_SALT) -> str:
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic_for_fixed_salt(guard):
    first = guard.salted_digest("ENT-042", FIXED_SALT)
    second = guard.salted_digest("ENT-042", FIXED_SALT)
    assert first == second
    assert first == _digest("ENT-042")


def test_salted_digest_changes_with_salt(guard):
    a = guard.salted_digest("ENT-042", "salt-a")
    b = guard.salted_digest("ENT-042", "salt-b")
    assert a != b, "salt must participate in the digest"


def test_salted_digest_changes_with_token(guard):
    a = guard.salted_digest("ENT-042", FIXED_SALT)
    b = guard.salted_digest("ENT-043", FIXED_SALT)
    assert a != b


def test_matching_digest_is_detected(guard):
    blocked = {_digest("ENT-042")}
    assert guard.digest_matches(_digest("ENT-042"), blocked) is True


def test_non_matching_digest_is_not_detected(guard):
    blocked = {_digest("ENT-042")}
    assert guard.digest_matches(_digest("ENT-043"), blocked) is False


def test_digest_comparison_is_case_insensitive_on_hex(guard):
    blocked = {_digest("ENT-042").upper()}
    assert guard.digest_matches(_digest("ENT-042").lower(), blocked) is True


# ---------------------------------------------------------------------------
# Malformed-line handling in the blocked-hash file
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard):
    raw = "\n".join(
        [
            "# header comment",
            "",
            _digest("ENT-001"),
            "   ",
            "  # indented comment",
            _digest("ENT-002"),
        ]
    )
    parsed = guard.parse_blocked_hashes(raw)
    assert parsed == {_digest("ENT-001"), _digest("ENT-002")}


def test_parse_blocked_hashes_rejects_malformed_digest(guard):
    with pytest.raises(guard.MalformedHashLineError):
        guard.parse_blocked_hashes("not-a-sha256-digest")


def test_parse_blocked_hashes_rejects_wrong_length(guard):
    with pytest.raises(guard.MalformedHashLineError):
        guard.parse_blocked_hashes("ab" * 31)  # 62 hex chars, not 64


def test_parse_blocked_hashes_rejects_non_hex(guard):
    with pytest.raises(guard.MalformedHashLineError):
        guard.parse_blocked_hashes("z" * 64)


def test_parse_blocked_hashes_empty_input_yields_empty_set(guard):
    assert guard.parse_blocked_hashes("") == set()


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_is_zero(guard):
    assert guard.exit_code_for(leaks=[], malformed=False) == 0


def test_exit_code_leak_is_one(guard):
    assert guard.exit_code_for(leaks=[("a.txt", 3)], malformed=False) == 1


def test_exit_code_malformed_is_two(guard):
    assert guard.exit_code_for(leaks=[], malformed=True) == 2


def test_exit_code_malformed_dominates_leak(guard):
    assert guard.exit_code_for(leaks=[("a.txt", 3)], malformed=True) == 2


# ---------------------------------------------------------------------------
# Injected-token falsification case
# ---------------------------------------------------------------------------


def test_injected_token_is_caught_by_guard(guard, tmp_path):
    """Falsification: plant a blocked token in a file and prove the guard sees it."""
    token = "ENT-042"
    blocked = {_digest(token)}
    target = tmp_path / "leaky.txt"
    target.write_text(f"prefix {token} suffix\n", encoding="utf-8")

    leaks = guard.scan_paths([tmp_path], blocked, FIXED_SALT)

    assert leaks, "injected blocked token was not detected"
    assert leaks[0][0].endswith("leaky.txt")
    assert leaks[0][1] == 1


def test_injected_token_not_reported_when_absent(guard, tmp_path):
    blocked = {_digest("ENT-042")}
    (tmp_path / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")
    assert guard.scan_paths([tmp_path], blocked, FIXED_SALT) == []


def test_leak_report_never_contains_blocked_value(guard, tmp_path):
    token = "ENT-042"
    blocked = {_digest(token)}
    (tmp_path / "leaky.txt").write_text(f"x {token} y\n", encoding="utf-8")
    leaks = guard.scan_paths([tmp_path], blocked, FIXED_SALT)
    rendered = guard.render_report(leaks)
    assert token not in rendered, "report must not print the blocked value"
    assert "leaky.txt" in rendered
    assert ":1" in rendered
