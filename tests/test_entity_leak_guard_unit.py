"""Unit tests for the pure hashing / matching logic of the entity leak guard.

BARCAN-TAG-06: these tests are written to falsify the guard, not to confirm it.
Every assertion is deterministic: the salt is fixed, no wall-clock or random
source is consulted, and no floating point value crosses a JSON boundary.
"""

import hashlib
import importlib.util
import pathlib

import pytest


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
GUARD_PATH = REPO_ROOT / "tools" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
 def guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


FIXED_SALT = "unit-test-salt-0001"


def _salted_digest(module, name: str, salt: str = FIXED_SALT) -> str:
    """Compute the guard's salted digest for a name using the module's own helper."""
    return module.salted_digest(name, salt)


def test_salted_digest_is_deterministic_for_fixed_salt(guard_module):
    first = _salted_digest(guard_module, "ENT-001")
    second = _salted_digest(guard_module, "ENT-001")
    assert first == second
    assert len(first) == 64
    assert all(c in "0123456789abcdef" for c in first)


def test_salted_digest_differs_across_salts(guard_module):
    a = _salted_digest(guard_module, "ENT-001", salt="salt-a")
    b = _salted_digest(guard_module, "ENT-001", salt="salt-b")
    assert a != b


def test_salted_digest_matches_reference_sha256(guard_module):
    """Tarski T-schema: the digest is true iff it equals the real SHA-256."""
    expected = hashlib.sha256((FIXED_SALT + "ENT-001").encode("utf-8")).hexdigest()
    assert _salted_digest(guard_module, "ENT-001") == expected


def test_matching_detects_blocked_token(guard_module):
    blocked = {_salted_digest(guard_module, "ENT-042")}
    assert guard_module.is_blocked("ENT-042", FIXED_SALT, blocked) is True


def test_matching_allows_clean_token(guard_module):
    blocked = {_salted_digest(guard_module, "ENT-042")}
    assert guard_module.is_blocked("ENT-007", FIXED_SALT, blocked) is False


def test_injected_token_falsification(guard_module):
    """Falsification case: a token injected into an otherwise clean line must be caught."""
    blocked = {_salted_digest(guard_module, "ENT-042")}
    line = "const x = 1; // ENT-042 leaked here"
    findings = guard_module.scan_line(line, FIXED_SALT, blocked)
    assert len(findings) == 1
    assert findings[0].token == "ENT-042"


def test_malformed_line_is_skipped_not_crashed(guard_module):
    """A line with invalid UTF-8 / control bytes must not abort the scan."""
    blocked = {_salted_digest(guard_module, "ENT-042")}
    malformed = "\x00\xff\xfe garbage \x01"
    findings = guard_module.scan_line(malformed, FIXED_SALT, blocked)
    assert findings == []


def test_malformed_blocklist_line_is_ignored(guard_module, tmp_path):
    """A blocklist file with a malformed line must load the valid entries and skip the bad one."""
    blocklist = tmp_path / "blocked_hashes.json"
    good = _salted_digest(guard_module, "ENT-042")
    blocklist.write_text(
        '{"hashes": ["' + good + '", "not-a-hex-digest"]}',
        encoding="utf-8",
    )
    loaded = guard_module.load_blocked_hashes(str(blocklist))
    assert good in loaded
    assert "not-a-hex-digest" not in loaded


def test_exit_code_clean(guard_module):
    assert guard_module.exit_code_for(findings=[], strict=False) == 0


def test_exit_code_leak_found(guard_module):
    finding = guard_module.Finding(path="a.py", line=3, token="ENT-042")
    assert guard_module.exit_code_for(findings=[finding], strict=False) == 1


def test_exit_code_strict_warns_as_failure(guard_module):
    finding = guard_module.Finding(path="a.py", line=3, token="ENT-042")
    assert guard_module.exit_code_for(findings=[finding], strict=True) == 2


def test_exit_code_malformed_input(guard_module):
    assert guard_module.exit_code_for(findings=None, strict=False) == 3
