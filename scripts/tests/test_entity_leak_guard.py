#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Proves:
  * an injected blocked hash token is caught and the guard exits non-zero,
    reporting only file path, line number and hash prefix;
  * a clean tree exits zero and reports files and hashes compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name.
"""

from __future__ import annotations

import hashlib
import io
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stdout, redirect_stderr

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPTS = os.path.dirname(HERE)
sys.path.insert(0, SCRIPTS)

import entity_leak_guard as guard  # noqa: E402


BLOCKED_NAME = "ProjectNightjar"
BLOCKED_HASH = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(content)


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.blocked_file = os.path.join(self.root, "blocked.json")
        _write(self.blocked_file, '{"blocked_hashes": ["%s"]}' % BLOCKED_HASH)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _run(self, roots):
        argv = ["--blocked-hashes", self.blocked_file]
        for r in roots:
            argv.extend(["--root", r])
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            rc = guard.main(argv)
        return rc, out.getvalue(), err.getvalue()

    def test_injected_blocked_token_is_caught(self) -> None:
        target = os.path.join(self.root, "src", "leak.py")
        _write(target, "x = 1\nname = '%s'\n" % BLOCKED_NAME)
        rc, out, err = self._run([self.root])
        self.assertEqual(rc, 1, msg=out + err)
        self.assertIn("LEAK", out)
        self.assertIn("leak.py:2", out)
        self.assertIn(BLOCKED_HASH[:guard.HASH_PREFIX_LEN], out)
        # The plaintext blocked name must never appear in output.
        self.assertNotIn(BLOCKED_NAME, out)
        self.assertNotIn(BLOCKED_NAME, err)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        _write(os.path.join(self.root, "src", "clean.py"), "value = 'harmless'\n")
        rc, out, err = self._run([self.root])
        self.assertEqual(rc, 0, msg=out + err)
        self.assertIn("files_scanned=", out)
        self.assertIn("hashes_compared=", out)
        self.assertIn("matches=0", out)
        self.assertNotIn(BLOCKED_NAME, out)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        with open(guard.__file__, "r", encoding="utf-8") as fh:
            source = fh.read()
        self.assertNotIn(BLOCKED_NAME, source)

    def test_plaintext_blocked_entry_is_rejected(self) -> None:
        bad = os.path.join(self.root, "bad.json")
        _write(bad, '["%s"]' % BLOCKED_NAME)
        argv = ["--blocked-hashes", bad, "--root", self.root]
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            rc = guard.main(argv)
        self.assertEqual(rc, 2)
        self.assertNotIn(BLOCKED_NAME, out.getvalue())
        self.assertNotIn(BLOCKED_NAME, err.getvalue())

    def test_single_implementation_covers_all_surfaces(self) -> None:
        # Code, prompt, log and context bundle surfaces are all scanned by the
        # same implementation via the shared extension list.
        for name in ("a.py", "b.prompt", "c.log", "d.bundle"):
            _write(os.path.join(self.root, "surfaces", name), "token = '%s'\n" % BLOCKED_NAME)
        rc, out, err = self._run([self.root])
        self.assertEqual(rc, 1, msg=out + err)
        for name in ("a.py", "b.prompt", "c.log", "d.bundle"):
            self.assertIn(name, out)


if __name__ == "__main__":
    unittest.main()
