"""End-to-end operator journey for the local verification runner."""

import contextlib
import io
import os
import tempfile
import unittest

from scripts import verify_local

SALT = "e2e-salt"


class VerifyLocalE2ETest(unittest.TestCase):
    def _repo(self, tmp, files):
        for name, text in files.items():
            path = os.path.join(tmp, name)
            os.makedirs(os.path.dirname(path), exist_ok=True) if os.path.dirname(path) else None
            with open(path, "w", encoding="utf-8") as handle:
                handle.write(text)

    def test_leak_aborts_and_reports_location_without_value(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._repo(tmp, {"src/app.py": "x = 'leaked-token'\n"})
            blocked = os.path.join(tmp, "blocked.txt")
            with open(blocked, "w", encoding="utf-8") as handle:
                handle.write("leaked-token\n")

            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code = verify_local.main(["--root", tmp, "--blocked", blocked, "--salt", SALT])
            printed = out.getvalue()

        self.assertNotEqual(code, 0)
        self.assertIn("ABORT before commit", printed)
        self.assertIn("src/app.py:1", printed)
        self.assertNotIn("leaked-token", printed)

    def test_clean_repo_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            self._repo(tmp, {"src/app.py": "x = 'safe'\n"})
            blocked = os.path.join(tmp, "blocked.txt")
            with open(blocked, "w", encoding="utf-8") as handle:
                handle.write("leaked-token\n")

            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code = verify_local.main(["--root", tmp, "--blocked", blocked, "--salt", SALT])

        self.assertEqual(code, 0)
        self.assertIn("clean", out.getvalue())


if __name__ == "__main__":
    unittest.main()
