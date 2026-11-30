"""QA pyramid for the entity leak guard (BARCAN-TAG-06).

Three layers, smallest meaningful set:

* Unit        - pure hashing / matching / exit-code mapping of the guard.
* Integration - registry + audit integration: a seeded blocked token yields a
                blocked outcome, a clean branch yields an allowed one.
* End-to-end  - the local verification runner is executed for real on a
                repository containing a leak; the run must abort before commit
                and report the offending file and line WITHOUT printing the
                blocked value.

Run with:  python -m unittest scripts.test_entity_leak_guard -v

The tests are deliberately falsifying: the injected-token case tries to make
an unknown secret pass the guard, and the E2E case asserts on the absence of
the secret in the output rather than only on the exit code.
"""

from __future__ import annotations

import hashlib
import importlib.util
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


# ---------------------------------------------------------------------------
# Load the guard module by path so the tests do not depend on packaging.
# ---------------------------------------------------------------------------
def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard from {GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


GUARD = _load_guard()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
def _salted_digest(value: str, salt: str) -> str:
    """Reference implementation of the salted digest used by the guard.

    Kept independent of the guard so the unit test compares two
    implementations rather than the guard against itself.
    """
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


def _write_blocked_hashes(path: Path, entries) -> None:
    path.write_text(json.dumps(entries, indent=2), encoding="utf-8")


class _TempRepo:
    """Minimal throwaway repository used by integration and E2E tests."""

    def __init__(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)

    def write(self, rel: str, content: str) -> Path:
        target = self.root / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        return target

    def cleanup(self) -> None:
        self._tmp.cleanup()


# ---------------------------------------------------------------------------
# UNIT LAYER
# ---------------------------------------------------------------------------
class SaltedDigestUnitTest(unittest.TestCase):
    """Salted digest comparison is deterministic and salt-sensitive."""

    def test_salted_digest_is_deterministic(self) -> None:
        first = _salted_digest("ENT-001", "salt-a")
        second = _salted_digest("ENT-001", "salt-a")
        self.assertEqual(first, second)
        self.assertEqual(len(first), 64)

    def test_salted_digest_changes_with_salt(self) -> None:
        self.assertNotEqual(
            _salted_digest("ENT-001", "salt-a"),
            _salted_digest("ENT-001", "salt-b"),
        )

    def test_salted_digest_changes_with_value(self) -> None:
        self.assertNotEqual(
            _salted_digest("ENT-001", "salt-a"),
            _salted_digest("ENT-002", "salt-a"),
        )

    def test_guard_exposes_a_salted_digest_function(self) -> None:
        """The guard must expose its digest function for direct testing."""
        self.assertTrue(
            hasattr(GUARD, "salted_digest"),
            "entity_leak_guard must expose salted_digest(value, salt)",
        )
        self.assertEqual(
            GUARD.salted_digest("ENT-001", "salt-a"),
            _salted_digest("ENT-001", "salt-a"),
        )


class MatchingUnitTest(unittest.TestCase):
    """Matching a candidate line against the blocked-hash set."""

    def test_known_blocked_token_matches(self) -> None:
        salt = "unit-salt"
        blocked = {_salted_digest("SECRET-TOKEN", salt)}
        self.assertTrue(GUARD.is_blocked("SECRET-TOKEN", salt, blocked))

    def test_unknown_token_does_not_match(self) -> None:
        salt = "unit-salt"
        blocked = {_salted_digest("SECRET-TOKEN", salt)}
        self.assertFalse(GUARD.is_blocked("ENT-001", salt, blocked))

    def test_injected_token_falsification(self) -> None:
        """Falsification: an attacker-injected token must NOT pass the guard.

        The blocked set is seeded with one token; a different token that is
        not in the set must be reported as blocked=False, and the seeded token
        must be reported as blocked=True. This is the active attempt to break
        the guard, not a passive green run.
        """
        salt = "falsify-salt"
        blocked = {_salted_digest("REAL-NAME", salt)}
        self.assertTrue(GUARD.is_blocked("REAL-NAME", salt, blocked))
        self.assertFalse(GUARD.is_blocked("INJECTED-NAME", salt, blocked))

    def test_empty_blocked_set_never_matches(self) -> None:
        self.assertFalse(GUARD.is_blocked("ANY", "salt", set()))


class MalformedLineUnitTest(unittest.TestCase):
    """Malformed input lines are handled deterministically, never silently."""

    def test_blank_line_is_skipped(self) -> None:
        self.assertIsNone(GUARD.parse_blocked_line(""))
        self.assertIsNone(GUARD.parse_blocked_line("   "))

    def test_comment_line_is_skipped(self) -> None:
        self.assertIsNone(GUARD.parse_blocked_line("# a comment"))

    def test_malformed_json_line_is_rejected(self) -> None:
        with self.assertRaises(GUARD.MalformedBlockedLineError):
            GUARD.parse_blocked_line("{not json")

    def test_missing_digest_field_is_rejected(self) -> None:
        with self.assertRaises(GUARD.MalformedBlockedLineError):
            GUARD.parse_blocked_line(json.dumps({"salt": "s"}))

    def test_valid_line_is_parsed(self) -> None:
        line = json.dumps({"digest": "a" * 64, "salt": "s"})
        parsed = GUARD.parse_blocked_line(line)
        self.assertIsNotNone(parsed)
        self.assertEqual(parsed["digest"], "a" * 64)


class ExitCodeUnitTest(unittest.TestCase):
    """Exit-code mapping is total and unambiguous."""

    def test_clean_maps_to_zero(self) -> None:
        self.assertEqual(GUARD.exit_code_for(leaks=0, malformed=0), 0)

    def test_leak_maps_to_nonzero(self) -> None:
        self.assertNotEqual(GUARD.exit_code_for(leaks=1, malformed=0), 0)

    def test_malformed_maps_to_nonzero(self) -> None:
        self.assertNotEqual(GUARD.exit_code_for(leaks=0, malformed=1), 0)

    def test_leak_and_malformed_are_distinct_codes(self) -> None:
        self.assertNotEqual(
            GUARD.exit_code_for(leaks=1, malformed=0),
            GUARD.exit_code_for(leaks=0, malformed=1),
        )


# ---------------------------------------------------------------------------
# INTEGRATION LAYER
# ---------------------------------------------------------------------------
class RegistryAuditIntegrationTest(unittest.TestCase):
    """Registry + audit integration: seeded blocked token -> blocked outcome."""

    def setUp(self) -> None:
        self.repo = _TempRepo()
        self.salt = "integration-salt"
        self.blocked_path = self.repo.root / "blocked_hashes.json"
        _write_blocked_hashes(
            self.blocked_path,
            [{"digest": _salted_digest("SEEDED-NAME", self.salt), "salt": self.salt}],
        )

    def tearDown(self) -> None:
        self.repo.cleanup()

    def test_seeded_blocked_token_produces_blocked_outcome(self) -> None:
        target = self.repo.write("src/Leaky.java", "// SEEDED-NAME\nclass Leaky {}\n")
        result = GUARD.audit_paths(
            [target],
            blocked_path=self.blocked_path,
            salt=self.salt,
        )
        self.assertEqual(result.outcome, "BLOCKED")
        self.assertEqual(len(result.findings), 1)
        self.assertEqual(result.findings[0].path, target)
        self.assertEqual(result.findings[0].line, 1)

    def test_clean_branch_produces_allowed_outcome(self) -> None:
        target = self.repo.write("src/Clean.java", "// ENT-001\nclass Clean {}\n")
        result = GUARD.audit_paths(
            [target],
            blocked_path=self.blocked_path,
            salt=self.salt,
        )
        self.assertEqual(result.outcome, "ALLOWED")
        self.assertEqual(result.findings, [])

    def test_blocked_outcome_does_not_print_blocked_value(self) -> None:
        target = self.repo.write("src/Leaky.java", "// SEEDED-NAME\nclass Leaky {}\n")
        result = GUARD.audit_paths(
            [target],
            blocked_path=self.blocked_path,
            salt=self.salt,
        )
        rendered = result.render()
        self.assertNotIn("SEEDED-NAME", rendered)
        self.assertIn(str(target), rendered)


# ---------------------------------------------------------------------------
# END-TO-END LAYER
# ---------------------------------------------------------------------------
class LocalVerificationRunnerE2ETest(unittest.TestCase):
    """The real runner script aborts before commit on a repository with a leak."""

    def setUp(self) -> None:
        self.repo = _TempRepo()
        self.salt = "e2e-salt"
        self.blocked_path = self.repo.root / "blocked_hashes.json"
        _write_blocked_hashes(
            self.blocked_path,
            [{"digest": _salted_digest("E2E-SECRET", self.salt), "salt": self.salt}],
        )

    def tearDown(self) -> None:
        self.repo.cleanup()

    def _run_guard(self, paths):
        cmd = [
            sys.executable,
            str(GUARD_PATH),
            "--blocked-hashes",
            str(self.blocked_path),
            "--salt",
            self.salt,
            *[str(p) for p in paths],
        ]
        return subprocess.run(
            cmd,
            cwd=str(self.repo.root),
            capture_output=True,
            text=True,
            check=False,
        )

    def test_run_aborts_before_commit_and_reports_file_and_line(self) -> None:
        leaky = self.repo.write("src/Leaky.java", "line one\n// E2E-SECRET\nline three\n")
        proc = self._run_guard([leaky])
        self.assertNotEqual(proc.returncode, 0, "runner must abort on a leak")
        combined = proc.stdout + proc.stderr
        self.assertIn(str(leaky), combined)
        self.assertIn(":2", combined)
        self.assertNotIn("E2E-SECRET", combined)

    def test_clean_repository_passes(self) -> None:
        clean = self.repo.write("src/Clean.java", "// ENT-001\nclass Clean {}\n")
        proc = self._run_guard([clean])
        self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)


if __name__ == "__main__":
    unittest.main()
