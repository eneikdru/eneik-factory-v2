#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests exist to prove the security property, not the happy path:

  * an injected blocked token is detected and the process exits non-zero;
  * the report of a leak contains only path, line number and hash prefix;
  * a clean tree exits zero and states how many files and hashes were
    compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name;
  * code, prompts, logs and context bundles are all covered by the same
    single implementation.

Run with:
    python3 -m unittest scripts/test_entity_leak_guard.py -v
"""

from __future__ import annotations

import contextlib
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD_PATH = os.path.join(HERE, "entity_leak_guard.py")

if HERE not in sys.path:
    sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402


# A synthetic token used only inside this test. It is not a real entity name;
# it exists so the test can hash it and prove the guard detects it without the
# guard ever being told the plaintext.
INJECTED_TOKEN = "Zq7SyntheticLeakProbeToken"


def write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


def write_registry(path: str, digests) -> None:
    write(path, json.dumps({"blocked_hashes": list(digests)}))


class LeakDetectionTest(unittest.TestCase):
    """An injected blocked token must be caught and reported blindly."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        self.digest = guard.sha256_hex(INJECTED_TOKEN)
        write_registry(self.registry, [self.digest])

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_injected_token_exits_non_zero(self) -> None:
        target = os.path.join(self.root, "src", "Leaky.java")
        write(target, "class Leaky {\n  String s = \"%s\";\n}\n" % INJECTED_TOKEN)

        stdout = io.StringIO()
        stderr = io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = guard.main(["--root", self.root, "--registry", self.registry])

        self.assertEqual(code, 1, "a detected leak must exit non-zero")
        output = stdout.getvalue()
        self.assertIn("LEAK", output)
        self.assertIn("Leaky.java:2", output)
        self.assertIn(self.digest[: guard.HASH_PREFIX_LEN], output)

    def test_leak_report_contains_no_plaintext(self) -> None:
        target = os.path.join(self.root, "prompts", "bundle.prompt")
        write(target, "context: %s\n" % INJECTED_TOKEN)

        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            code = guard.main(["--root", self.root, "--registry", self.registry])

        self.assertEqual(code, 1)
        self.assertNotIn(INJECTED_TOKEN, stdout.getvalue())

    def test_json_report_contains_no_plaintext(self) -> None:
        target = os.path.join(self.root, "logs", "run.log")
        write(target, "%s\n" % INJECTED_TOKEN)

        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            code = guard.main(
                ["--root", self.root, "--registry", self.registry, "--json"]
            )

        self.assertEqual(code, 1)
        payload = json.loads(stdout.getvalue())
        self.assertTrue(payload["leaked"])
        self.assertNotIn(INJECTED_TOKEN, stdout.getvalue())
        for match in payload["matches"]:
            self.assertEqual(
                sorted(match.keys()), ["hash_prefix", "line", "path"]
            )

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        write(os.path.join(self.root, "src", "Clean.java"), "class Clean {}\n")
        write(os.path.join(self.root, "docs", "note.md"), "nothing here\n")

        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            code = guard.main(["--root", self.root, "--registry", self.registry])

        self.assertEqual(code, 0)
        output = stdout.getvalue()
        self.assertIn("result: CLEAN", output)
        self.assertIn("compared", output)
        self.assertIn("across", output)
        self.assertIn("blocked hashes", output)

    def test_all_surfaces_covered_by_one_implementation(self) -> None:
        surfaces = {
            "code": os.path.join(self.root, "src", "A.java"),
            "prompt": os.path.join(self.root, "prompts", "p.prompt"),
            "log": os.path.join(self.root, "logs", "r.log"),
            "context": os.path.join(self.root, "context", "c.json"),
        }
        for path in surfaces.values():
            write(path, "%s\n" % INJECTED_TOKEN)

        report = guard.scan(self.root, {self.digest})
        hit_paths = {os.path.basename(m.path) for m in report.matches}

        self.assertEqual(
            hit_paths,
            {"A.java", "p.prompt", "r.log", "c.json"},
            "every surface must be scanned by the same walk",
        )

    def test_skipped_directories_are_not_scanned(self) -> None:
        write(
            os.path.join(self.root, ".eneik", "records", "x.json"),
            "%s\n" % INJECTED_TOKEN,
        )
        write(os.path.join(self.root, "src", "Clean.java"), "class Clean {}\n")

        report = guard.scan(self.root, {self.digest})
        self.assertFalse(report.leaked)


class RegistryHardeningTest(unittest.TestCase):
    """The registry must refuse anything that is not a SHA-256 digest."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.registry = os.path.join(self.tmp.name, "blocked_hashes.json")

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_plaintext_entry_is_rejected(self) -> None:
        write_registry(self.registry, [INJECTED_TOKEN])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(self.registry)

    def test_short_digest_is_rejected(self) -> None:
        write_registry(self.registry, ["abc123"])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(self.registry)

    def test_missing_registry_is_rejected(self) -> None:
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(os.path.join(self.tmp.name, "absent.json"))

    def test_valid_digest_is_accepted(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        write_registry(self.registry, [digest.upper()])
        self.assertEqual(guard.load_blocked_hashes(self.registry), {digest})


class GuardSourceIsBlindTest(unittest.TestCase):
    """The guard's own source must not carry a plaintext blocked name."""

    def test_guard_source_has_no_registry_plaintext(self) -> None:
        with open(GUARD_PATH, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(INJECTED_TOKEN, source)

    def test_shipped_registry_holds_digests_only(self) -> None:
        registry_path = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        with open(registry_path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        for entry in payload.get("blocked_hashes", []):
            self.assertEqual(len(entry), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in entry.lower()))


class CommandLineGateTest(unittest.TestCase):
    """The exit code is the gate; verify it through a real subprocess."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "blocked_hashes.json")
        write_registry(self.registry, [guard.sha256_hex(INJECTED_TOKEN)])

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def run_guard(self, *extra):
        return subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                self.root,
                "--registry",
                self.registry,
                *extra,
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_subprocess_leak_exit_code_and_blind_output(self) -> None:
        write(os.path.join(self.root, "src", "Leaky.java"), INJECTED_TOKEN + "\n")
        result = self.run_guard()

        self.assertEqual(result.returncode, 1)
        self.assertNotIn(INJECTED_TOKEN, result.stdout)
        self.assertNotIn(INJECTED_TOKEN, result.stderr)

    def test_subprocess_clean_exit_code(self) -> None:
        write(os.path.join(self.root, "src", "Clean.java"), "class Clean {}\n")
        result = self.run_guard()

        self.assertEqual(result.returncode, 0)
        self.assertIn("result: CLEAN", result.stdout)

    def test_subprocess_bad_registry_exits_two(self) -> None:
        write_registry(self.registry, [INJECTED_TOKEN])
        result = self.run_guard()

        self.assertEqual(result.returncode, 2)
        self.assertNotIn(INJECTED_TOKEN, result.stderr)


if __name__ == "__main__":
    unittest.main()
