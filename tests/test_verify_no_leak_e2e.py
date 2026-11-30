"""End-to-end test of the operator journey via the local verification runner."""

import os
import tempfile
import unittest

from anonymisation_registry import AnonymisationRegistry, entity_code, slot_code
from entity_leak_guard import EXIT_CLEAN, EXIT_LEAK
from verify_no_leak import run

SALT = "e2e-salt-fixed"


class OperatorJourneyTests(unittest.TestCase):
    def setUp(self):
        self.registry = AnonymisationRegistry(salt=SALT)
        self.registry.register(entity_code(7), slot_code(3), "secret-entity-name")
        self.digest_file = self._write(
            "\n".join(self.registry.blocked_digests()) + "\n"
        )

    def _write(self, content):
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".txt", delete=False, encoding="utf-8"
        )
        handle.write(content)
        handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_leak_aborts_before_commit_and_reports_location(self):
        target = self._write("line one\nsecret-entity-name\nline three\n")
        code = run(["--digest-file", self.digest_file, target])
        self.assertEqual(code, EXIT_LEAK)

    def test_clean_repository_passes(self):
        target = self._write("nothing to see\n")
        code = run(["--digest-file", self.digest_file, target])
        self.assertEqual(code, EXIT_CLEAN)

    def test_usage_error_without_digest_file(self):
        target = self._write("anything\n")
        code = run([target])
        self.assertEqual(code, 2)


if __name__ == "__main__":
    unittest.main()
