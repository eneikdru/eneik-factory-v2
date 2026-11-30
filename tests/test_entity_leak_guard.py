"""Unit tests for scripts/entity_leak_guard.py.

Covers the pure hashing/matching logic and exit-code mapping of the
entity leak guard, including the injected-token falsification case
required by the QA acceptance criteria (BARCAN-TAG-06).

All fixtures use fixed, synthetic tokens and a fixed salt so every
assertion is reproducible; no real entity names are used.
"""

import hashlib
import importlib.util
import os
import sys

import pytest


GUARD_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "scripts",
    "entity_leak_guard.py",
)


@pytest.fixture(scope="module")
def guard():
    """Import the guard module from its script path."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


FIXED_SALT = "test-salt-0000"


def _digest(token, salt=FIXED_SALT):
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic(guard):
    """Same token + same salt must always produce the same digest."""
    first = guard.salted_digest("ENT-001", FIXED_SALT)
    second = guard.salted_digest("ENT-001", FIXED_SALT)
    assert first == second
    assert first == _digest("ENT-001")


def test_salted_digest_differs_by_salt(guard):
    """Different salts must produce different digests for the same token."""
    a = guard.salted_digest("ENT-001", "salt-a")
    b = guard.salted_digest("ENT-001", "salt-b")
    assert a != b


def test_salted_digest_differs_by_token(guard):
    """Different tokens must produce different digests under the same salt."""
    a = guard.salted_digest("ENT-001", FIXED_SALT)
    b = guard.salted_digest("ENT-002", FIXED_SALT)
    assert a != b


def test_digest_match_accepts_known_blocked_hash(guard):
    """A digest present in the blocked set must be reported as a match."""
    blocked = {_digest("ENT-001")}
    assert guard.is_blocked("ENT-001", FIXED_SALT, blocked) is True


def test_digest_match_rejects_unknown_token(guard):
    """A token whose digest is not in the blocked set must not match."""
    blocked = {_digest("ENT-001")}
    assert guard.is_blocked("ENT-002", FIXED_SALT, blocked) is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard):
    """Blank lines and comments must be ignored, not treated as hashes."""
    raw = "\n".join(
        [
            "# comment line",
            "",
            _digest("ENT-001"),
            "   ",
            _digest("ENT-002"),
        ]
    )
    parsed = guard.parse_blocked_hashes(raw)
    assert parsed == {_digest("ENT-001"), _digest("ENT-002")}


def test_parse_blocked_hashes_rejects_malformed_digest(guard):
    """A non-hex, wrong-length line must raise a clear error, not be silently dropped."""
    raw = "not-a-sha256-digest"
    with pytest.raises(ValueError):
        guard.parse_blocked_hashes(raw)


def test_parse_blocked_hashes_accepts_empty_input(guard):
    """An empty file must yield an empty blocked set."""
    assert guard.parse_blocked_hashes("") == set()


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_when_no_leak(guard):
    """A clean scan must map to exit code 0."""
    assert guard.exit_code_for(findings=[]) == 0


def test_exit_code_leak_when_findings_present(guard):
    """Any finding must map to a non-zero exit code."""
    findings = [{"file": "a.txt", "line": 3}]
    assert guard.exit_code_for(findings=findings) != 0


def test_exit_code_error_on_guard_failure(guard):
    """An internal guard error must map to a distinct non-zero exit code."""
    assert guard.exit_code_for(error=True) != 0
    assert guard.exit_code_for(error=True) != guard.exit_code_for(
        findings=[{"file": "a.txt", "line": 3}]
    )


# ---------------------------------------------------------------------------
# Injected-token falsification case
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(guard):
    """Falsification: a blocked token injected into a file must be caught.

    This is the active attempt to break the guard, not a passive green run.
    """
    blocked = {_digest("ENT-001")}
    content = "line one\nthis line leaks ENT-001 here\nline three\n"
    findings = guard.scan_text("fixture.txt", content, FIXED_SALT, blocked)
    assert len(findings) == 1
    assert findings[0]["file"] == "fixture.txt"
    assert findings[0]["line"] == 2


def test_injected_token_value_is_not_printed(guard):
    """The offending value must never appear in the finding payload."""
    blocked = {_digest("ENT-001")}
    content = "leak ENT-001\n"
    findings = guard.scan_text("fixture.txt", content, FIXED_SALT, blocked)
    assert findings
    rendered = repr(findings)
    assert "ENT-001" not in rendered


def test_clean_content_produces_no_findings(guard):
    """Content without any blocked token must produce no findings."""
    blocked = {_digest("ENT-001")}
    content = "nothing to see here\n"
    assert guard.scan_text("fixture.txt", content, FIXED_SALT, blocked) == []
