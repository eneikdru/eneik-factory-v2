#!/usr/bin/env python3
"""Falsification test: the leak guard must catch an injected blocked hash token."""

import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")


class EntityLeakGuardTest(unittest.TestCase):

    def test_catches_injected_blocked_token(self):
        with tempfile.TemporaryDirectory() as tmp:
            blocked = os.path.join(tmp, "blocked.txt")
            scan_dir = os.path.join(tmp, "logs")
            os.makedirs(scan_dir)
            with open(blocked, "w", encoding="utf-8") as handle:
                handle.write("deadbeefcafe\n")
            with open(os.path.join(scan_dir, "debug.log"), "w", encoding="utf-8") as handle:
                handle.write("DEBUG resolving ENT-042 token=deadbeefcafe\n")
            completed = subprocess.run(
                [sys.executable, GUARD, "--blocked", blocked, "--scan", scan_dir],
                check=False,
                capture_output=True,
                text=True,
            )
            self.assertEqual(1, completed.returncode, completed.stderr)

    def test_passes_clean_log(self):
        with tempfile.TemporaryDirectory() as tmp:
            blocked = os.path.join(tmp, "blocked.txt")
            scan_dir = os.path.join(tmp, "logs")
            os.makedirs(scan_dir)
            with open(blocked, "w", encoding="utf-8") as handle:
                handle.write("deadbeefcafe\n")
            with open(os.path.join(scan_dir, "debug.log"), "w", encoding="utf-8") as handle:
                handle.write("DEBUG resolving ENT-042 slot=SLOT-BETA\n")
            completed = subprocess.run(
                [sys.executable, GUARD, "--blocked", blocked, "--scan", scan_dir],
                check=False,
                capture_output=True,
                text=True,
            )
            self.assertEqual(0, completed.returncode, completed.stderr)

    def test_empty_blocked_list_refuses_to_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            blocked = os.path.join(tmp, "blocked.txt")
            scan_dir = os.path.join(tmp, "logs")
            os.makedirs(scan_dir)
            open(blocked, "w", encoding="utf-8").close()
            completed = subprocess.run(
                [sys.executable, GUARD, "--blocked", blocked, "--scan", scan_dir],
                check=False,
                capture_output=True,
                text=True,
            )
            self.assertEqual(2, completed.returncode, completed.stderr)


if __name__ == "__main__":
    unittest.main()
