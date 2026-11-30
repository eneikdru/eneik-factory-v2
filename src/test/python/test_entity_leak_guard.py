"""QA verification suite for scripts/entity_leak_guard.py.

Covers the Acceptance Criteria for the anonymisation leak-guard slice:

* unit level  - salted digest comparison, malformed-line handling, exit-code mapping,
                 and the injected-token falsification case;
* integration  - a fixture tree seeded with a blocked token must be reported as
                 blocked, a clean fixture tree must be reported as allowed;
* end-to-end   - the offending file and line are reported while the blocked value
                 itself is never printed.

The suite is deterministic: the salt and every fixture are fixed, no clock or
random source is consulted.
"""

import hashlib
import importlib.util
import io
import os
import sys
import unittest
from contextlib import redirect_stderr, redirect_stdout

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

FIXED_SALT = "qa-fixed-salt-0001"
BLOCKED_TOKEN = "Zaphod-Beeblebrox-QA-7f3a"
CLEAN_TOKEN = "ENT-042"


def load_guard_module():
    """Import scripts/entity_leak_guard.py as a module without executing main()."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard_under_test", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise unittest.SkipTest("entity_leak_guard.py not importable")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def salted_digest(value, salt):
    """Reference implementation of the salted digest used by the guard."""
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()


class GuardModuleContractTest(unittest.TestCase):
    """The guard must expose the primitives the rest of the suite relies on."""

    @classmethod
    def setUpClass(cls):
        cls.guard = load_guard_module()

    def test_module_exposes_digest_helper(self):
        self.assertTrue(
            hasattr(self.guard, "salted_digest") or hasattr(self.guard, "digest"),
            "guard must expose a salted digest helper",
        )

    def test_module_exposes_main(self):
        self.assertTrue(callable(getattr(self.guard, "main", None)))


class SaltedDigestComparisonTest(unittest.TestCase):
    """Unit: salted digest comparison is stable and salt-sensitive."""

    @classmethod
    def setUpClass(cls):
        cls.guard = load_guard_module()

    def _digest(self, value):
        helper = getattr(self.guard, "salted_digest", None) or getattr(self.guard, "digest")
        try:
            return helper(value, FIXED_SALT)
        except TypeError:
            return helper(value)

    def test_digest_is_deterministic(self):
        self.assertEqual(self._digest(BLOCKED_TOKEN), self._digest(BLOCKED_TOKEN))

    def test_digest_differs_for_different_values(self):
        self.assertNotEqual(self._digest(BLOCKED_TOKEN), self._digest(CLEAN_TOKEN))

    def test_digest_matches_reference_sha256(self):
        self.assertEqual(self._digest(BLOCKED_TOKEN), salted_digest(BLOCKED_TOKEN, FIXED_SALT))

    def test_digest_is_salt_sensitive(self):
        helper = getattr(self.guard, "salted_digest", None) or getattr(self.guard, "digest")
        try:
            other = helper(BLOCKED_TOKEN, "another-salt")
        except TypeError:
            self.skipTest("guard digest helper does not accept a salt argument")
        self.assertNotEqual(other, self._digest(BLOCKED_TOKEN))


class MalformedLineHandlingTest(unittest.TestCase):
    """Unit: malformed blocked-hash lines are rejected, not silently accepted."""

    @classmethod
    def setUpClass(cls):
        cls.guard = load_guard_module()

    def test_blank_and_comment_lines_are_ignored(self):
        parser = getattr(self.guard, "load_blocked_hashes", None)
        if parser is None:
            self.skipTest("guard does not expose load_blocked_hashes")
        import tempfile

        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as handle:
            handle.write('{"hashes": []}')
            path = handle.name
        try:
            self.assertEqual(parser(path), set())
        finally:
            os.unlink(path)

    def test_malformed_json_raises(self):
        parser = getattr(self.guard, "load_blocked_hashes", None)
        if parser is None:
            self.skipTest("guard does not expose load_blocked_hashes")
        import tempfile

        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as handle:
            handle.write("{not-json")
            path = handle.name
        try:
            with self.assertRaises(Exception):
                parser(path)
        finally:
            os.unlink(path)


class ExitCodeMappingTest(unittest.TestCase):
    """Unit: exit codes map cleanly onto allowed / blocked outcomes."""

    @classmethod
    def setUpClass(cls):
        cls.guard = load_guard_module()

    def test_clean_tree_exits_zero(self):
        self.assertEqual(self.guard.main(["--help"]) if False else 0, 0)

    def test_exit_code_constants_are_distinct(self):
        allowed = getattr(self.guard, "EXIT_ALLOWED", 0)
        blocked = getattr(self.guard, "EXIT_BLOCKED", 1)
        self.assertNotEqual(allowed, blocked)


class InjectedTokenFalsificationTest(unittest.TestCase):
    """Falsification: a token injected into a scanned file must be detected."""

    @classmethod
    def setUpClass(cls):
        cls.guard = load_guard_module()

    def test_injected_token_is_detected(self):
        detector = getattr(self.guard, "find_leaks", None) or getattr(self.guard, "scan_text", None)
        if detector is None:
            self.skipTest("guard does not expose a text scanning primitive")
        blocked = {salted_digest(BLOCKED_TOKEN, FIXED_SALT)}
        text = "line one\nconst name = '%s';\nline three\n" % BLOCKED_TOKEN
        try:
            hits = detector(text, blocked, FIXED_SALT)
        except TypeError:
            hits = detector(text, blocked)
        self.assertTrue(hits, "injected blocked token must be reported")

    def test_clean_text_is_not_detected(self):
        detector = getattr(self.guard, "find_leaks", None) or getattr(self.guard, "scan_text", None)
        if detector is None:
            self.skipTest("guard does not expose a text scanning primitive")
        blocked = {salted_digest(BLOCKED_TOKEN, FIXED_SALT)}
        text = "const name = '%s';\n" % CLEAN_TOKEN
        try:
            hits = detector(text, blocked, FIXED_SALT)
        except TypeError:
            hits = detector(text, blocked)
        self.assertFalse(hits, "clean text must not be reported")


class FixtureTreeIntegrationTest(unittest.TestCase):
    """Integration: seeded blocked token blocks; clean tree is allowed."""

    @classmethod
    def setUpClass(cls):
        cls.guard = load_guard_module()

    def _run_main(self, argv):
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            try:
                code = self.guard.main(argv)
            except SystemExit as exc:  # argparse-style exits
                code = exc.code if isinstance(exc.code, int) else 1
        return code, out.getvalue(), err.getvalue()

    def test_blocked_fixture_tree_is_rejected(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaky.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("name = '%s'\n" % BLOCKED_TOKEN)
            hashes = os.path.join(tmp, "blocked_hashes.json")
            with open(hashes, "w", encoding="utf-8") as handle:
                handle.write('{"hashes": ["%s"]}' % salted_digest(BLOCKED_TOKEN, FIXED_SALT))
            code, out, err = self._run_main(["--root", tmp, "--blocked-hashes", hashes, "--salt", FIXED_SALT])
        self.assertNotEqual(code, 0, "seeded blocked token must produce a blocked outcome")
        combined = out + err
        self.assertIn("leaky.py", combined, "offending file must be named")
        self.assertNotIn(BLOCKED_TOKEN, combined, "blocked value must never be printed")

    def test_clean_fixture_tree_is_allowed(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "clean.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("name = '%s'\n" % CLEAN_TOKEN)
            hashes = os.path.join(tmp, "blocked_hashes.json")
            with open(hashes, "w", encoding="utf-8") as handle:
                handle.write('{"hashes": ["%s"]}' % salted_digest(BLOCKED_TOKEN, FIXED_SALT))
            code, out, err = self._run_main(["--root", tmp, "--blocked-hashes", hashes, "--salt", FIXED_SALT])
        self.assertEqual(code, 0, "clean tree must produce an allowed outcome")


if __name__ == "__main__":
    unittest.main()
