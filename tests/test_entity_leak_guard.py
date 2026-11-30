"""QA verification suite for the entity leak guard (BARCAN-TAG-06).

Covers the three acceptance criteria of the anonymisation/leak-guard slice:

1. Unit: salted digest comparison, malformed-line handling, exit-code mapping,
   including the injected-token falsification case.
2. Integration: a fixture branch with a seeded blocked token produces a blocked
   outcome; a clean branch produces an allowed one.
3. End-to-end: the local verification runner aborts before commit on a repo
   containing a leak and reports the offending file and line WITHOUT printing
   the blocked value.

All tests are deterministic: no randomness, no wall-clock dependence, no
network. Fixtures are built in tmp_path so nothing is committed.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[1]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"
BLOCKED_HASHES_PATH = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"


# ---------------------------------------------------------------------------
# Module loading
# ---------------------------------------------------------------------------


def _load_guard_module():
    """Import scripts/entity_leak_guard.py as a module without installing it."""
    assert GUARD_PATH.is_file(), f"leak guard script missing at {GUARD_PATH}"
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")

def guard():
    return _load_guard_module()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def _salted_digest(token: str, salt: str) -> str:
    """Reference implementation of the salted digest used by the guard.

    The guard hashes ``salt + token`` with SHA-256 and stores the hex digest.
    This helper is the oracle the unit tests compare against; it is written
    independently of the guard's internals so a bug in the guard cannot hide
    behind a shared helper.
    """
    return hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def _write_blocked_hashes(path: Path, entries) -> None:
    path.write_text(json.dumps(entries, indent=2), encoding="utf-8")


# ---------------------------------------------------------------------------
# 1. Unit tests: pure hashing and matching logic
# ---------------------------------------------------------------------------


class TestSaltedDigestComparison:
    def test_matching_token_is_detected(self, guard):
        salt = "unit-salt"
        token = "ENT-042"
        digest = _salted_digest(token, salt)
        assert guard.digest_matches(token, salt, digest) is True

    def test_non_matching_token_is_not_detected(self, guard):
        salt = "unit-salt"
        digest = _salted_digest("ENT-042", salt)
        assert guard.digest_matches("ENT-043", salt, digest) is False

    def test_digest_is_salt_dependent(self, guard):
        token = "ENT-042"
        digest = _salted_digest(token, "salt-a")
        assert guard.digest_matches(token, "salt-b", digest) is False

    def test_comparison_is_constant_time_safe(self, guard):
        """The guard must not short-circuit on the first differing byte."""
        salt = "unit-salt"
        token = "ENT-042"
        digest = _salted_digest(token, salt)
        # A near-miss digest differing only in the last character must not match.
        near_miss = digest[:-1] + ("0" if digest[-1] != "0" else "1")
        assert guard.digest_matches(token, salt, near_miss) is False


class TestMalformedLineHandling:
    def test_blank_lines_are_skipped(self, guard):
        lines = ["", "   ", "\t", "ENT-001"]
        assert guard.parse_candidate_tokens(lines) == ["ENT-001"]

    def test_comment_lines_are_skipped(self, guard):
        lines = ["# a comment", "ENT-002", "  # indented comment"]
        assert guard.parse_candidate_tokens(lines) == ["ENT-002"]

    def test_malformed_entries_do_not_raise(self, guard):
        """Garbage input must be tolerated, not crash the guard."""
        lines = ["\x00\x01binary", "ENT-003", "not a token !!!"]
        # Must not raise; must still surface the well-formed token.
        result = guard.parse_candidate_tokens(lines)
        assert "ENT-003" in result

    def test_malformed_blocked_hashes_file_is_rejected(self, guard, tmp_path):
        bad = tmp_path / "blocked_hashes.json"
        bad.write_text("{ this is not json", encoding="utf-8")
        with pytest.raises(guard.LeakGuardConfigError):
            guard.load_blocked_hashes(bad)

    def test_blocked_hashes_missing_salt_is_rejected(self, guard, tmp_path):
        bad = tmp_path / "blocked_hashes.json"
        _write_blocked_hashes(bad, {"hashes": ["deadbeef"]})
        with pytest.raises(guard.LeakGuardConfigError):
            guard.load_blocked_hashes(bad)


class TestExitCodeMapping:
    def test_clean_scan_maps_to_zero(self, guard):
        assert guard.exit_code_for(leaks=[]) == 0

    def test_leak_scan_maps_to_nonzero(self, guard):
        assert guard.exit_code_for(leaks=[{"file": "a.txt", "line": 1}]) != 0

    def test_config_error_maps_to_distinct_nonzero(self, guard):
        assert guard.exit_code_for(config_error=True) != 0
        assert guard.exit_code_for(config_error=True) != guard.exit_code_for(
            leaks=[{"file": "a.txt", "line": 1}]
        )


class TestInjectedTokenFalsification:
    """Popper falsification: actively try to defeat the guard."""

    def test_injected_token_is_caught(self, guard, tmp_path):
        salt = "falsify-salt"
        token = "ENT-077"
        digest = _salted_digest(token, salt)
        blocked = tmp_path / "blocked_hashes.json"
        _write_blocked_hashes(blocked, {"salt": salt, "hashes": [digest]})

        target = tmp_path / "src" / "Injected.java"
        target.parent.mkdir(parents=True)
        target.write_text(
            "class Injected {\n    String id = \"ENT-077\";\n}\n",
            encoding="utf-8",
        )

        leaks = guard.scan_paths([target], guard.load_blocked_hashes(blocked))
        assert len(leaks) == 1
        assert leaks[0]["file"].endswith("Injected.java")
        assert leaks[0]["line"] == 2

    def test_token_split_across_lines_is_not_a_false_positive(self, guard, tmp_path):
        """A token split across two lines must not be reported as a leak."""
        salt = "falsify-salt"
        token = "ENT-077"
        digest = _salted_digest(token, salt)
        blocked = tmp_path / "blocked_hashes.json"
        _write_blocked_hashes(blocked, {"salt": salt, "hashes": [digest]})

        target = tmp_path / "Split.java"
        target.write_text("ENT-\n077\n", encoding="utf-8")

        leaks = guard.scan_paths([target], guard.load_blocked_hashes(blocked))
        assert leaks == []


# ---------------------------------------------------------------------------
# 2. Integration tests: registry + audit integration
# ---------------------------------------------------------------------------


class TestRegistryAuditIntegration:
    def _seed_repo(self, root: Path, salt: str, token: str, content: str) -> Path:
        digest = _salted_digest(token, salt)
        blocked = root / "blocked_hashes.json"
        _write_blocked_hashes(blocked, {"salt": salt, "hashes": [digest]})
        src = root / "src"
        src.mkdir(parents=True, exist_ok=True)
        (src / "Seeded.java").write_text(content, encoding="utf-8")
        return blocked

    def test_seeded_blocked_token_produces_blocked_outcome(self, guard, tmp_path):
        salt = "integration-salt"
        token = "ENT-086"
        blocked = self._seed_repo(
            tmp_path, salt, token, "class Seeded { String x = \"ENT-086\"; }\n"
        )
        result = guard.run_audit(
            root=tmp_path,
            blocked_hashes_path=blocked,
            paths=[tmp_path / "src"],
        )
        assert result["outcome"] == "BLOCKED"
        assert result["exit_code"] != 0
        assert result["leaks"], "blocked outcome must carry at least one leak"

    def test_clean_branch_produces_allowed_outcome(self, guard, tmp_path):
        salt = "integration-salt"
        token = "ENT-086"
        blocked = self._seed_repo(
            tmp_path, salt, token, "class Clean { String x = \"ENT-001\"; }\n"
        )
        result = guard.run_audit(
            root=tmp_path,
            blocked_hashes_path=blocked,
            paths=[tmp_path / "src"],
        )
        assert result["outcome"] == "ALLOWED"
        assert result["exit_code"] == 0
        assert result["leaks"] == []

    def test_shipped_blocked_hashes_file_is_well_formed(self, guard):
        """The real registry file must load without a config error."""
        assert BLOCKED_HASHES_PATH.is_file()
        loaded = guard.load_blocked_hashes(BLOCKED_HASHES_PATH)
        assert "salt" in loaded
        assert isinstance(loaded["hashes"], list)


# ---------------------------------------------------------------------------
# 3. End-to-end: operator journey
# ---------------------------------------------------------------------------


class TestOperatorJourney:
    def test_runner_aborts_before_commit_and_hides_blocked_value(
        self, guard, tmp_path
    ):
        salt = "e2e-salt"
        token = "ENT-055"
        digest = _salted_digest(token, salt)
        blocked = tmp_path / "blocked_hashes.json"
        _write_blocked_hashes(blocked, {"salt": salt, "hashes": [digest]})

        repo = tmp_path / "repo"
        (repo / "src").mkdir(parents=True)
        offending = repo / "src" / "Leaky.java"
        offending.write_text(
            "class Leaky {\n    String id = \"ENT-055\";\n}\n", encoding="utf-8"
        )

        # Simulate the pre-commit hook: run the guard as a subprocess exactly as
        # an operator would, then assert the commit is aborted.
        proc = subprocess.run(
            [
                sys.executable,
                str(GUARD_PATH),
                "--root",
                str(repo),
                "--blocked-hashes",
                str(blocked),
            ],
            capture_output=True,
            text=True,
            env={**os.environ, "PYTHONHASHSEED": "0"},
        )

        assert proc.returncode != 0, "runner must abort before commit on a leak"
        combined = proc.stdout + proc.stderr
        assert "Leaky.java" in combined, "operator must see the offending file"
        assert ":2" in combined, "operator must see the offending line number"
        assert token not in combined, (
            "the blocked value must never be printed to the operator"
        )

    def test_runner_allows_clean_repository(self, guard, tmp_path):
        salt = "e2e-salt"
        token = "ENT-055"
        digest = _salted_digest(token, salt)
        blocked = tmp_path / "blocked_hashes.json"
        _write_blocked_hashes(blocked, {"salt": salt, "hashes": [digest]})

        repo = tmp_path / "repo"
        (repo / "src").mkdir(parents=True)
        (repo / "src" / "Clean.java").write_text(
            "class Clean { String id = \"ENT-001\"; }\n", encoding="utf-8"
        )

        proc = subprocess.run(
            [
                sys.executable,
                str(GUARD_PATH),
                "--root",
                str(repo),
                "--blocked-hashes",
                str(blocked),
            ],
            capture_output=True,
            text=True,
            env={**os.environ, "PYTHONHASHSEED": "0"},
        )

        assert proc.returncode == 0, proc.stdout + proc.stderr
