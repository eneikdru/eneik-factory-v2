"""Unit tests for the pure hashing and matching logic of entity_leak_guard.

Role: BARCAN-TAG-06 (QA Automation).
Epistemic contract (Popper D008): each test is an active attempt to falsify the
guard, not a passive smoke run. A green suite means the falsification attempt
failed, not that the guard is proven correct.
"""

from __future__ import annotations

import hashlib
import importlib.util
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    """Load scripts/entity_leak_guard.py as a module without executing main()."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard module from {GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
@

def guard():
    return _load_guard_module()


def _salted_digest(salt: str, token: str) -> str:
    """Reference implementation of the salted digest used by the guard."""
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def test_salted_digest_matches_reference_implementation(guard):
    salt = "unit-test-salt"
    token = "ENT-042"
    expected = _salted_digest(salt, token)
    actual = guard.salted_digest(salt, token)
    assert actual == expected


def test_salted_digest_is_salt_dependent(guard):
    token = "ENT-042"
    assert guard.salted_digest("salt-a", token) != guard.salted_digest("salt-b", token)


def test_salted_digest_is_token_dependent(guard):
    salt = "unit-test-salt"
    assert guard.salted_digest(salt, "ENT-042") != guard.salted_digest(salt, "ENT-043")


def test_matching_line_reports_file_and_line_without_value(guard, tmp_path):
    salt = "unit-test-salt"
    token = "ENT-042"
    digest = _salted_digest(salt, token)
    target = tmp_path / "leaky.txt"
    target.write_text(f"clean line\nthis line contains {token} here\n", encoding="utf-8")

    findings = guard.scan_paths([target], salt=salt, blocked_digests={digest})

    assert len(findings) == 1
    finding = findings[0]
    assert finding.path == str(target)
    assert finding.line_number == 2
    rendered = repr(finding)
    assert token not in rendered, "finding must never echo the blocked value"


def test_clean_file_produces_no_findings(guard, tmp_path):
    salt = "unit-test-salt"
    digest = _salted_digest(salt, "ENT-042")
    target = tmp_path / "clean.txt"
    target.write_text("nothing to see here\n", encoding="utf-8")

    findings = guard.scan_paths([target], salt=salt, blocked_digests={digest})
    assert findings == []


def test_malformed_blocked_line_is_skipped_not_crashing(guard, tmp_path):
    """A malformed entry in the blocked-hashes file must not abort the scan."""
    blocked_file = tmp_path / "blocked_hashes.json"
    blocked_file.write_text(
        '{"hashes": ["not-a-hex-digest", "", "' + "0" * 64 + '"]}',
        encoding="utf-8",
    )

    digests = guard.load_blocked_digests(blocked_file)
    assert "0" * 64 in digests
    assert "not-a-hex-digest" not in digests
    assert "" not in digests


def test_malformed_blocked_file_raises_guard_error(guard, tmp_path):
    blocked_file = tmp_path / "blocked_hashes.json"
    blocked_file.write_text("this is not json", encoding="utf-8")

    with pytest.raises(guard.GuardError):
        guard.load_blocked_digests(blocked_file)


@pytest.mark.parametrize(
    "findings,expected_exit",
    [
        ([], 0),
        ([object()], 1),
    ],
)
def test_exit_code_mapping(guard, findings, expected_exit):
    assert guard.exit_code_for(findings) == expected_exit


def test_injected_token_falsification(guard, tmp_path):
    """Falsification case: inject a blocked token and prove the guard catches it.

    If this test ever passes with zero findings, the guard is broken.
    """
    salt = "unit-test-salt"
    token = "ENT-042"
    digest = _salted_digest(salt, token)
    target = tmp_path / "injected.txt"
    target.write_text(f"prefix {token} suffix\n", encoding="utf-8")

    findings = guard.scan_paths([target], salt=salt, blocked_digests={digest})
    assert findings, "injected blocked token must be detected"
    assert guard.exit_code_for(findings) == 1
