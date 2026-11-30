#!/usr/bin/env python3
"""Tests for the blind SHA-256 entity leak guard.

Coverage map (BARCAN-TAG-06 acceptance criteria):
  * salted/plain digest comparison and matching logic  -> TestHashing, TestMatching
  * malformed-line handling                            -> TestMalformedInput
  * exit-code mapping (0 clean / 1 leak / 2 config)    -> TestExitCodes
  * injected-token falsification case                  -> TestFalsification
  * registry + audit integration on a fixture branch   -> TestIntegration
  * end-to-end operator journey (abort before commit)  -> TestEndToEnd

All tests are hermetic: temporary directories, temporary registries, no
network, no clock, no randomness. The blocked plaintext is generated inside
the test and never written to any committed artefact.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402


# A synthetic blocked name used only inside tests. It is never committed to the
# registry; the registry only ever receives its SHA-256 digest.
BLOCKED_NAME = "Zzyzx Qworbex"
BLOCKED_DIGEST = guard.sha256_hex(BLOCKED_NAME)


def write(path: str, text: str) -> str:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(text)
    return path


def write_registry(path: str, digests) -> str:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


class TestHashing(unittest.TestCase):
    def test_sha256_hex_is_lowercase_64_chars(self):
        digest = guard.sha256_hex("abc")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())
        self.assertTrue(all(c in "0123456789abcdef" for c in digest))

    def test_sha256_hex_is_deterministic(self):
        self.assertEqual(guard.sha256_hex("abc"), guard.sha256_hex("abc"))

    def test_sha256_hex_differs_for_different_input(self):
        self.assertNotEqual(guard.sha256_hex("abc"), guard.sha256_hex("abd"))

    def test_normalise_hash_lowercases_and_strips(self):
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")


class TestRegistryLoading(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def test_loads_object_form(self):
        path = write_registry(os.path.join(self.tmp.name, "reg.json"), [BLOCKED_DIGEST])
        self.assertEqual(guard.load_blocked_hashes(path), {BLOCKED_DIGEST})

    def test_loads_bare_list_form(self):
        path = os.path.join(self.tmp.name, "reg.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump([BLOCKED_DIGEST], handle)
        self.assertEqual(guard.load_blocked_hashes(path), {BLOCKED_DIGEST})

    def test_missing_registry_raises(self):
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(os.path.join(self.tmp.name, "nope.json"))

    def test_plaintext_entry_is_rejected(self):
        path = write_registry(os.path.join(self.tmp.name, "reg.json"), [BLOCKED_NAME])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_non_hex_entry_is_rejected(self):
        path = write_registry(os.path.join(self.tmp.name, "reg.json"), ["z" * 64])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_wrong_length_entry_is_rejected(self):
        path = write_registry(os.path.join(self.tmp.name, "reg.json"), ["a" * 63])
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)

    def test_malformed_json_raises(self):
        path = write(os.path.join(self.tmp.name, "reg.json"), "{not json")
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(path)


class TestMatching(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def test_clean_file_produces_no_match(self):
        path = write(os.path.join(self.tmp.name, "a.py"), "print('hello world')\n")
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertFalse(report.leaked)
        self.assertEqual(report.matches, [])
        self.assertEqual(report.files_scanned, 1)

    def test_blocked_token_is_matched(self):
        path = write(os.path.join(self.tmp.name, "a.py"), "x = '%s'\n" % BLOCKED_NAME)
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        self.assertEqual(report.matches[0].line, 1)
        self.assertEqual(report.matches[0].hash_prefix, BLOCKED_DIGEST[:12])

    def test_match_reports_path_and_line_only(self):
        path = write(
            os.path.join(self.tmp.name, "nested", "b.md"),
            "line one\nline two %s\n" % BLOCKED_NAME,
        )
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked)
        match = report.matches[0]
        self.assertEqual(match.line, 2)
        self.assertEqual(match.path, path)
        rendered = guard.format_report(report)
        self.assertNotIn(BLOCKED_NAME, rendered)
        self.assertIn("hash_prefix=", rendered)

    def test_adjacent_token_pair_is_matched(self):
        # The blocked name contains a space; the guard must hash adjacent pairs.
        path = write(os.path.join(self.tmp.name, "c.txt"), "prefix %s suffix\n" % BLOCKED_NAME)
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked)

    def test_empty_registry_never_matches(self):
        path = write(os.path.join(self.tmp.name, "a.py"), "x = '%s'\n" % BLOCKED_NAME)
        report = guard.scan(self.tmp.name, set(), files=[path])
        self.assertFalse(report.leaked)


class TestMalformedInput(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def test_binary_extension_is_not_scanned(self):
        path = write(os.path.join(self.tmp.name, "blob.png"), BLOCKED_NAME)
        self.assertFalse(guard.is_scannable(path))

    def test_unknown_extension_is_not_scanned(self):
        path = write(os.path.join(self.tmp.name, "blob.unknownext"), BLOCKED_NAME)
        self.assertFalse(guard.is_scannable(path))

    def test_known_extension_is_scanned(self):
        path = write(os.path.join(self.tmp.name, "a.java"), "class A {}\n")
        self.assertTrue(guard.is_scannable(path))

    def test_skipped_directory_is_not_walked(self):
        write(os.path.join(self.tmp.name, "node_modules", "x.js"), BLOCKED_NAME)
        write(os.path.join(self.tmp.name, "src", "ok.js"), "const a = 1;\n")
        found = list(guard.iter_scannable_files(self.tmp.name))
        self.assertTrue(all("node_modules" not in p for p in found))
        self.assertTrue(any(p.endswith("ok.js") for p in found))

    def test_undecodable_bytes_do_not_crash(self):
        path = os.path.join(self.tmp.name, "weird.txt")
        with open(path, "wb") as handle:
            handle.write(b"\xff\xfe not utf-8 \x00\x01\n")
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertFalse(report.leaked)
        self.assertEqual(report.files_scanned, 1)

    def test_missing_file_is_skipped(self):
        report = guard.scan(
            self.tmp.name,
            {BLOCKED_DIGEST},
            files=[os.path.join(self.tmp.name, "does-not-exist.txt")],
        )
        self.assertFalse(report.leaked)
        self.assertEqual(report.files_scanned, 0)


class TestExitCodes(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.registry = write_registry(
            os.path.join(self.tmp.name, "reg.json"), [BLOCKED_DIGEST]
        )

    def test_clean_tree_exits_zero(self):
        write(os.path.join(self.tmp.name, "tree", "a.py"), "print('ok')\n")
        code = guard.main(
            ["--root", os.path.join(self.tmp.name, "tree"),
             "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(code, 0)

    def test_leak_exits_one(self):
        write(os.path.join(self.tmp.name, "tree", "a.py"), "x = '%s'\n" % BLOCKED_NAME)
        code = guard.main(
            ["--root", os.path.join(self.tmp.name, "tree"),
             "--registry", self.registry, "--quiet"]
        )
        self.assertEqual(code, 1)

    def test_missing_registry_exits_two(self):
        code = guard.main(
            ["--root", self.tmp.name,
             "--registry", os.path.join(self.tmp.name, "absent.json"),
             "--quiet"]
        )
        self.assertEqual(code, 2)

    def test_plaintext_registry_exits_two(self):
        bad = write_registry(os.path.join(self.tmp.name, "bad.json"), [BLOCKED_NAME])
        code = guard.main(["--root", self.tmp.name, "--registry", bad, "--quiet"])
        self.assertEqual(code, 2)


class TestFalsification(unittest.TestCase):
    """Actively try to defeat the guard; each attempt must be caught."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def test_injected_token_in_comment_is_caught(self):
        path = write(
            os.path.join(self.tmp.name, "src", "Main.java"),
            "// injected: %s\nclass Main {}\n" % BLOCKED_NAME,
        )
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked, "injected token in a comment must be caught")

    def test_injected_token_in_json_string_is_caught(self):
        path = write(
            os.path.join(self.tmp.name, "cfg.json"),
            json.dumps({"note": BLOCKED_NAME}),
        )
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked, "injected token in JSON must be caught")

    def test_injected_token_in_markdown_is_caught(self):
        path = write(
            os.path.join(self.tmp.name, "doc.md"),
            "# Title\n\nMentions %s inline.\n" % BLOCKED_NAME,
        )
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked, "injected token in markdown must be caught")

    def test_guard_output_never_contains_plaintext(self):
        path = write(os.path.join(self.tmp.name, "a.py"), "x = '%s'\n" % BLOCKED_NAME)
        report = guard.scan(self.tmp.name, {BLOCKED_DIGEST}, files=[path])
        self.assertTrue(report.leaked)
        self.assertNotIn(BLOCKED_NAME, guard.format_report(report))
        self.assertNotIn(BLOCKED_NAME, json.dumps(report.as_dict()))


class TestIntegration(unittest.TestCase):
    """Registry + audit integration on a fixture branch."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.registry = write_registry(
            os.path.join(self.tmp.name, "reg.json"), [BLOCKED_DIGEST]
        )

    def _run(self, root):
        return guard.main(["--root", root, "--registry", self.registry, "--quiet"])

    def test_seeded_blocked_token_blocks(self):
        root = os.path.join(self.tmp.name, "branch-blocked")
        write(os.path.join(root, "src", "app.py"), "NAME = '%s'\n" % BLOCKED_NAME)
        self.assertEqual(self._run(root), 1, "seeded blocked token must block")

    def test_clean_branch_allows(self):
        root = os.path.join(self.tmp.name, "branch-clean")
        write(os.path.join(root, "src", "app.py"), "NAME = 'ENT-001'\n")
        self.assertEqual(self._run(root), 0, "clean branch must be allowed")

    def test_blocked_then_cleaned_allows(self):
        root = os.path.join(self.tmp.name, "branch-fixed")
        target = os.path.join(root, "src", "app.py")
        write(target, "NAME = '%s'\n" % BLOCKED_NAME)
        self.assertEqual(self._run(root), 1)
        write(target, "NAME = 'ENT-001'\n")
        self.assertEqual(self._run(root), 0)


class TestEndToEnd(unittest.TestCase):
    """Operator journey: run the guard as a subprocess and inspect output."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.registry = write_registry(
            os.path.join(self.tmp.name, "reg.json"), [BLOCKED_DIGEST]
        )
        self.script = os.path.join(HERE, "entity_leak_guard.py")

    def _run(self, root):
        return subprocess.run(
            [sys.executable, self.script,
             "--root", root, "--registry", self.registry],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leak_aborts_and_reports_file_and_line_without_value(self):
        root = os.path.join(self.tmp.name, "repo")
        target = write(
            os.path.join(root, "src", "leaky.py"),
            "first line\nsecond line %s\n" % BLOCKED_NAME,
        )
        result = self._run(root)
        self.assertEqual(result.returncode, 1, "leak must abort the run")
        self.assertIn(target, result.stdout)
        self.assertIn(":2", result.stdout)
        self.assertNotIn(BLOCKED_NAME, result.stdout)
        self.assertNotIn(BLOCKED_NAME, result.stderr)

    def test_clean_repo_exits_zero(self):
        root = os.path.join(self.tmp.name, "repo")
        write(os.path.join(root, "src", "clean.py"), "print('ok')\n")
        result = self._run(root)
        self.assertEqual(result.returncode, 0)
        self.assertIn("CLEAN", result.stdout)


if __name__ == "__main__":
    unittest.main()
