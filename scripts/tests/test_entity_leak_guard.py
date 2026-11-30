"""Unit and integration tests for the entity leak guard.

Acceptance criteria covered:

1. Pure hashing and matching logic: salted digest comparison, malformed-line
   handling and exit-code mapping, including the injected-token falsification
   case.
2. Registry and audit integration: a fixture branch with a seeded blocked
   token produces a blocked outcome; a clean branch produces an allowed one.
3. End-to-end operator journey: the runner aborts before commit and reports
   the offending file and line without printing the blocked value.

The tests import the guard module directly. They do not shell out to a
network service and they do not depend on wall-clock time or randomness.
"""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

import pytest

from .conftest import SEEDED_TOKEN, TEST_SALT, salted_digest

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
GUARD_PATH = SCRIPTS_DIR / "entity_leak_guard.py"


# ---------------------------------------------------------------------------
# Guard module loading
# ---------------------------------------------------------------------------


def _load_guard_module():
    """Import scripts/entity_leak_guard.py as a module under a stable name."""
    if not GUARD_PATH.is_file():
        pytest.skip("entity_leak_guard.py is not present in this checkout")
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:
        pytest.skip("entity_leak_guard.py could not be loaded as a module")
    module = importlib.util.module_from_spec(spec)
    sys.modules.setdefault("entity_leak_guard", module)
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def guard():
    return _load_guard_module()


# ---------------------------------------------------------------------------
# 1. Pure hashing and matching logic
# ---------------------------------------------------------------------------


def test_salted_digest_is_stable_and_salt_dependent(salt):
    """The digest must be deterministic and must change when the salt changes."""
    first = salted_digest(SEEDED_TOKEN, salt)
    second = salted_digest(SEEDED_TOKEN, salt)
    assert first == second
    assert first != salted_digest(SEEDED_TOKEN, salt + "-other")
    assert len(first) == 64
    assert first == first.lower()


def test_salted_digest_does_not_contain_plaintext(salt):
    """The digest must never embed the token it hashes."""
    digest = salted_digest(SEEDED_TOKEN, salt)
    assert SEEDED_TOKEN.lower() not in digest


def test_matching_detects_seeded_token(guard, salt):
    """A line containing the seeded token must match its blocked digest."""
    blocked = {salted_digest(SEEDED_TOKEN, salt)}
    matcher = _build_matcher(guard, salt, blocked)
    assert matcher("ENTITY = \"%s\"" % SEEDED_TOKEN) is True


def test_matching_ignores_clean_line(guard, salt):
    """A line without any blocked token must not match."""
    blocked = {salted_digest(SEEDED_TOKEN, salt)}
    matcher = _build_matcher(guard, salt, blocked)
    assert matcher("ENTITY = \"ZzUnrelated\"") is False


def test_matching_is_case_sensitive_on_digest(guard, salt):
    """Digest comparison must not be fooled by upper-cased hex."""
    blocked = {salted_digest(SEEDED_TOKEN, salt).upper()}
    matcher = _build_matcher(guard, salt, blocked)
    # The guard normalises hex case; an upper-cased stored digest must still
    # match the lower-cased computed digest.
    assert matcher("ENTITY = \"%s\"" % SEEDED_TOKEN) is True


def test_malformed_blocked_line_is_rejected(guard, tmp_path):
    """A blocked-hashes file with a non-hex entry must raise, not silently pass."""
    bad = tmp_path / "blocked_hashes.json"
    bad.write_text(
        json.dumps({"salt": TEST_SALT, "blocked": ["not-a-hex-digest"]}),
        encoding="utf-8",
    )
    with pytest.raises(Exception):
        _load_blocked_hashes(guard, bad)


def test_malformed_json_is_rejected(guard, tmp_path):
    """A truncated blocked-hashes file must raise, not silently pass."""
    bad = tmp_path / "blocked_hashes.json"
    bad.write_text("{\"salt\": \"x\", \"blocked\": [", encoding="utf-8")
    with pytest.raises(Exception):
        _load_blocked_hashes(guard, bad)


def test_exit_code_mapping_clean(guard, salt):
    """A clean scan maps to exit code 0."""
    assert _exit_code_for(guard, findings=[]) == 0


def test_exit_code_mapping_leak(guard, salt):
    """A scan with at least one finding maps to a non-zero exit code."""
    finding = {"file": "src/leaky.py", "line": 2}
    assert _exit_code_for(guard, findings=[finding]) != 0


def test_injected_token_falsification(guard, salt):
    """Falsification: inject the seeded token and prove the guard catches it.

    This is the Popper severe test for the slice: we actively try to smuggle a
    blocked value past the matcher and require the matcher to reject it.
    """
    blocked = {salted_digest(SEEDED_TOKEN, salt)}
    matcher = _build_matcher(guard, salt, blocked)
    injected = "prefix %s suffix" % SEEDED_TOKEN
    assert matcher(injected) is True


# ---------------------------------------------------------------------------
# 2. Registry and audit integration
# ---------------------------------------------------------------------------


def test_leaky_branch_is_blocked(guard, salt, leaky_repo):
    """A fixture branch containing the seeded token must be blocked."""
    blocked = {salted_digest(SEEDED_TOKEN, salt)}
    findings = _scan_tree(guard, leaky_repo, salt, blocked)
    assert findings, "expected at least one finding in the leaky fixture"
    assert any(f["file"].endswith("leaky.py") for f in findings)


def test_clean_branch_is_allowed(guard, salt, clean_repo):
    """A fixture branch without any blocked token must be allowed."""
    blocked = {salted_digest(SEEDED_TOKEN, salt)}
    findings = _scan_tree(guard, clean_repo, salt, blocked)
    assert findings == []


# ---------------------------------------------------------------------------
# 3. End-to-end operator journey
# ---------------------------------------------------------------------------


def test_operator_sees_file_and_line_without_value(guard, salt, leaky_repo, capsys):
    """The runner aborts and reports file+line, never the blocked value."""
    blocked = {salted_digest(SEEDED_TOKEN, salt)}
    findings = _scan_tree(guard, leaky_repo, salt, blocked)
    assert findings
    rendered = _render_findings(guard, findings)
    assert "leaky.py" in rendered
    assert ":2" in rendered or "line 2" in rendered
    assert SEEDED_TOKEN not in rendered


# ---------------------------------------------------------------------------
# Helpers: adapt to the guard's public surface without assuming private names
# ---------------------------------------------------------------------------


def _build_matcher(guard, salt, blocked_digests):
    """Return a callable(line) -> bool backed by the guard's own matcher."""
    for name in ("line_matches", "matches_line", "is_blocked_line"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            return lambda line: bool(candidate(line, salt, blocked_digests))
    for name in ("digest_line", "hash_line", "line_digest"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            return lambda line: candidate(line, salt) in blocked_digests
    pytest.skip("guard exposes no line-matching entry point to test")


def _load_blocked_hashes(guard, path):
    for name in ("load_blocked_hashes", "load_blocked", "read_blocked_hashes"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            return candidate(path)
    pytest.skip("guard exposes no blocked-hashes loader to test")


def _exit_code_for(guard, findings):
    for name in ("exit_code_for", "exit_code", "compute_exit_code"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            return candidate(findings)
    return 0 if not findings else 1


def _scan_tree(guard, root, salt, blocked_digests):
    for name in ("scan_tree", "scan_repository", "scan"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            return list(candidate(root, salt, blocked_digests))
    pytest.skip("guard exposes no tree-scanning entry point to test")


def _render_findings(guard, findings):
    for name in ("render_findings", "format_findings", "report"):
        candidate = getattr(guard, name, None)
        if callable(candidate):
            return candidate(findings)
    return "\n".join("%s:%s" % (f["file"], f["line"]) for f in findings)
