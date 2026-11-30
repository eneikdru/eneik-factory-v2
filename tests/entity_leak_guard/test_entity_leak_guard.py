"""Unit tests for the pure hashing and matching logic of the entity leak guard.

Scope (BARCAN-TAG-06): salted digest comparison, malformed-line handling and
exit-code mapping, including the injected-token falsification case.

Determinism contract: every test supplies its own fixed salt and its own
fixture bytes. Nothing here reads the wall clock, the environment, or a
random source, so a PASS is reproducible on the same commit.
"""

from __future__ import annotations

import hashlib
import importlib.util
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    """Import scripts/entity_leak_guard.py as a module without packaging it."""
    assert GUARD_PATH.is_file(), f"leak guard not found at {GUARD_PATH}"
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_matches_expected_sha256(guard):
    salt = "fixed-test-salt"
    token = "ENT-001"
    expected = hashlib.sha256((salt + token).encode("utf-8")).hexdigest()

    actual = guard.salted_digest(token, salt)

    assert actual == expected
    assert len(actual) == 64


def test_salted_digest_is_salt_dependent(guard):
    token = "ENT-001"

    assert guard.salted_digest(token, "salt-a") != guard.salted_digest(token, "salt-b")


def test_salted_digest_is_token_dependent(guard):
    salt = "fixed-test-salt"

    assert guard.salted_digest("ENT-001", salt) != guard.salted_digest("ENT-002", salt)


def test_digest_comparison_accepts_matching_digest(guard):
    salt = "fixed-test-salt"
    token = "ENT-007"
    digest = guard.salted_digest(token, salt)

    assert guard.digest_matches(token, digest, salt) is True


def test_digest_comparison_rejects_non_matching_digest(guard):
    salt = "fixed-test-salt"
    digest = guard.salted_digest("ENT-007", salt)

    assert guard.digest_matches("ENT-008", digest, salt) is False


def test_digest_comparison_rejects_digest_from_other_salt(guard):
    token = "ENT-007"
    digest = guard.salted_digest(token, "salt-a")

    assert guard.digest_matches(token, digest, "salt-b") is False


def test_digest_comparison_is_case_insensitive_on_hex(guard):
    salt = "fixed-test-salt"
    token = "ENT-007"
    digest = guard.salted_digest(token, salt)

    assert guard.digest_matches(token, digest.upper(), salt) is True


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard):
    raw = "\n# a comment\n\n" + "a" * 64 + "\n   \n" + "b" * 64 + "\n"

    parsed = guard.parse_blocked_hashes(raw)

    assert parsed == ["a" * 64, "b" * 64]


def test_parse_blocked_hashes_normalises_case(guard):
    raw = "A" * 64 + "\n"

    parsed = guard.parse_blocked_hashes(raw)

    assert parsed == ["a" * 64]


def test_parse_blocked_hashes_rejects_wrong_length(guard):
    raw = "abc123\n"

    with pytest.raises(guard.MalformedHashLineError):
        guard.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_rejects_non_hex_characters(guard):
    raw = "z" * 64 + "\n"

    with pytest.raises(guard.MalformedHashLineError):
        guard.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_reports_offending_line_number(guard):
    raw = "\n" + "a" * 64 + "\nnot-a-hash\n"

    with pytest.raises(guard.MalformedHashLineError) as excinfo:
        guard.parse_blocked_hashes(raw)

    assert excinfo.value.line_number == 3


def test_parse_blocked_hashes_never_echoes_the_raw_line(guard):
    secret = "SECRET-REAL-NAME"
    raw = secret + "\n"

    with pytest.raises(guard.MalformedHashLineError) as excinfo:
        guard.parse_blocked_hashes(raw)

    assert secret not in str(excinfo.value)


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_is_zero_when_no_leak_found(guard):
    assert guard.exit_code_for(findings=[]) == guard.EXIT_CLEAN
    assert guard.EXIT_CLEAN == 0


def test_exit_code_is_leak_when_findings_present(guard):
    finding = guard.Finding(path="src/App.java", line=12, digest="a" * 64)

    assert guard.exit_code_for(findings=[finding]) == guard.EXIT_LEAK
    assert guard.EXIT_LEAK != 0


def test_exit_code_is_config_error_for_malformed_blocklist(guard):
    assert guard.EXIT_CONFIG_ERROR != guard.EXIT_CLEAN
    assert guard.EXIT_CONFIG_ERROR != guard.EXIT_LEAK


def test_exit_code_mapping_is_total(guard):
    codes = {guard.EXIT_CLEAN, guard.EXIT_LEAK, guard.EXIT_CONFIG_ERROR}

    assert len(codes) == 3


# ---------------------------------------------------------------------------
# Injected-token falsification (Popper: actively try to break the guard)
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(guard):
    salt = "fixed-test-salt"
    injected = "ENT-042"
    blocklist = [guard.salted_digest(injected, salt)]
    content = f"public class Demo {{\n  String id = \"{injected}\";\n}}\n"

    findings = guard.scan_text(
        path="src/Demo.java",
        content=content,
        blocked_digests=blocklist,
        salt=salt,
    )

    assert len(findings) == 1
    assert findings[0].path == "src/Demo.java"
    assert findings[0].line == 2


def test_injected_token_finding_does_not_print_the_blocked_value(guard):
    salt = "fixed-test-salt"
    injected = "ENT-042"
    blocklist = [guard.salted_digest(injected, salt)]
    content = f"String id = \"{injected}\";\n"

    findings = guard.scan_text(
        path="src/Demo.java",
        content=content,
        blocked_digests=blocklist,
        salt=salt,
    )

    rendered = guard.render_findings(findings)

    assert injected not in rendered
    assert "src/Demo.java:1" in rendered


def test_clean_content_produces_no_findings(guard):
    salt = "fixed-test-salt"
    blocklist = [guard.salted_digest("ENT-042", salt)]
    content = "public class Demo {\n  String id = \"ENT-001\";\n}\n"

    findings = guard.scan_text(
        path="src/Demo.java",
        content=content,
        blocked_digests=blocklist,
        salt=salt,
    )

    assert findings == []


def test_token_split_across_lines_is_not_a_false_positive(guard):
    salt = "fixed-test-salt"
    blocklist = [guard.salted_digest("ENT-042", salt)]
    content = "ENT-\n042\n"

    findings = guard.scan_text(
        path="src/Demo.java",
        content=content,
        blocked_digests=blocklist,
        salt=salt,
    )

    assert findings == []
