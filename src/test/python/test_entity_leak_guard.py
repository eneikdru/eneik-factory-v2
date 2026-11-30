"""Falsification suite for the blind SHA-256 entity leak guard.

Role: BARCAN-TAG-06 (QA Automation).

Epistemic stance (Popper, D008): a guard that only passes on a clean tree is
not proven to work. Every test here either injects a defect and asserts the
guard refuses, or asserts a structural invariant that would silently break the
gate (registry accepting plaintext, report leaking plaintext, exit code not
propagating).

No plaintext blocked name is ever written into the repository: fixtures are
built inside ``tempfile`` directories and the blocked token is generated at
test time.
"""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    """Import scripts/entity_leak_guard.py as a module without packaging it."""

    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# A token that is deliberately not a real blocked name. It is generated here
# and only ever written into temporary directories.
INJECTED_TOKEN = "ZzInjectedLeakToken9f3a"
INJECTED_DIGEST = guard.sha256_hex(INJECTED_TOKEN)


class RegistryValidationTest(unittest.TestCase):
    """Falsify the registry loader: it must refuse anything but hex digests."""

    def _write_registry(self, directory: str, payload) -> str:
        path = os.path.join(directory, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(payload, handle)
        return path

    def test_accepts_valid_digest_list(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, {"blocked_hashes": [INJECTED_DIGEST]})
            loaded = guard.load_blocked_hashes(path)
            self.assertEqual(loaded, {INJECTED_DIGEST})

    def test_accepts_bare_list_form(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, [INJECTED_DIGEST])
            loaded = guard.load_blocked_hashes(path)
            self.assertEqual(loaded, {INJECTED_DIGEST})

    def test_rejects_plaintext_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, {"blocked_hashes": [INJECTED_TOKEN]})
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_non_hex_digest(self):
        with tempfile.TemporaryDirectory() as tmp:
            bogus = "z" * 64
            path = self._write_registry(tmp, {"blocked_hashes": [bogus]})
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_rejects_missing_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            missing = os.path.join(tmp, "does-not-exist.json")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(missing)

    def test_rejects_non_string_entry(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self._write_registry(tmp, {"blocked_hashes": [12345]})
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)


class HashComparisonTest(unittest.TestCase):
    """Falsify the hash comparison: an injected token must be found."""

    def test_sha256_is_stable_and_lowercase(self):
        digest = guard.sha256_hex(INJECTED_TOKEN)
        self.assertEqual(digest, INJECTED_DIGEST)
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, digest.lower())

    def test_scan_finds_injected_token_in_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % INJECTED_TOKEN)

            report = guard.scan(tmp, {INJECTED_DIGEST})

            self.assertTrue(report.leaked)
            self.assertEqual(len(report.matches), 1)
            match = report.matches[0]
            self.assertEqual(match.path, target)
            self.assertEqual(match.hash_prefix, INJECTED_DIGEST[: guard.HASH_PREFIX_LEN])

    def test_scan_clean_tree_reports_no_matches(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "clean.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = 'nothing_to_see_here'\n")

            report = guard.scan(tmp, {INJECTED_DIGEST})

            self.assertFalse(report.leaked)
            self.assertEqual(report.matches, [])
            self.assertEqual(report.files_scanned, 1)

    def test_report_never_contains_plaintext(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "leaking.py")
            with open(target, "w", encoding="utf-8") as handle:
                handle.write("value = '%s'\n" % INJECTED_TOKEN)

            report = guard.scan(tmp, {INJECTED_DIGEST})
            rendered = guard.format_report(report)
            as_json = json.dumps(report.as_dict())

            self.assertNotIn(INJECTED_TOKEN, rendered)
            self.assertNotIn(INJECTED_TOKEN, as_json)
            self.assertIn(INJECTED_DIGEST[: guard.HASH_PREFIX_LEN], rendered)
            self.assertIn(target, rendered)


class GuardCliIntegrationTest(unittest.TestCase):
    """Drive the guard as a subprocess: the exit code is the gate."""

    def _run_guard(self, root: str, registry: str):
        return subprocess.run(
            [
                sys.executable,
                GUARD_PATH,
                "--root",
                root,
                "--registry",
                registry,
                "--json",
            ],
            capture_output=True,
            text=True,
            cwd=REPO_ROOT,
        )

    def _write_registry(self, directory: str) -> str:
        path = os.path.join(directory, "blocked_hashes.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [INJECTED_DIGEST]}, handle)
        return path

    def test_leaking_tree_exits_non_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._write_registry(tmp)
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "leak.md"), "w", encoding="utf-8") as handle:
                handle.write("the token %s must be caught\n" % INJECTED_TOKEN)

            result = self._run_guard(tree, registry)

            self.assertEqual(result.returncode, 1, result.stderr)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(len(payload["matches"]), 1)
            self.assertEqual(payload["matches"][0]["path"], os.path.join(tree, "leak.md"))
            self.assertNotIn(INJECTED_TOKEN, result.stdout)

    def test_clean_tree_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._write_registry(tmp)
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "clean.md"), "w", encoding="utf-8") as handle:
                handle.write("nothing blocked here\n")

            result = self._run_guard(tree, registry)

            self.assertEqual(result.returncode, 0, result.stderr)
            payload = json.loads(result.stdout)
            self.assertFalse(payload["leaked"])
            self.assertEqual(payload["matches"], [])

    def test_missing_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as tmp:
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            missing = os.path.join(tmp, "missing.json")

            result = self._run_guard(tree, missing)

            self.assertEqual(result.returncode, 2)


class RepositoryInvariantTest(unittest.TestCase):
    """Structural invariants that keep the gate honest in CI."""

    def test_committed_registry_holds_only_digests(self):
        registry_path = os.path.join(
            REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
        )
        with open(registry_path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        for entry in payload.get("blocked_hashes", []):
            self.assertIsInstance(entry, str)
            self.assertEqual(len(entry), 64)
            self.assertTrue(all(c in "0123456789abcdef" for c in entry))

    def test_guard_does_not_require_plaintext_in_repo(self):
        """The guard must work with an empty registry and no plaintext names."""

        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "empty.json")
            with open(registry, "w", encoding="utf-8") as handle:
                json.dump({"blocked_hashes": []}, handle)
            tree = os.path.join(tmp, "tree")
            os.makedirs(tree)
            with open(os.path.join(tree, "a.py"), "w", encoding="utf-8") as handle:
                handle.write("print('hello')\n")

            report = guard.scan(tree, guard.load_blocked_hashes(registry))

            self.assertFalse(report.leaked)
            self.assertEqual(report.registry_size, 0)


if __name__ == "__main__":
    unittest.main()
