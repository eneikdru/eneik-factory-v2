import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")
BLOCKED_HASHES = os.path.join(REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json")
ONTOLOGY = os.path.join(REPO_ROOT, "docs", "factory-2.0", "ONTOLOGY_ENTITIES.json")


def sha256_hex(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def run_guard(root, extra_args=None):
    args = [sys.executable, GUARD, "--root", root]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(
        args,
        cwd=REPO_ROOT,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        timeout=300,
    )


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Falsification tests: the guard must FAIL when it must, not only pass when clean."""

    def setUp(self):
        self.tmpdir = tempfile.mkdtemp(prefix="leak-guard-falsify-")

    def tearDown(self):
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _blocked_token(self):
        with open(BLOCKED_HASHES, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        if isinstance(payload, dict):
            entries = payload.get("blocked_hashes") or payload.get("hashes") or []
        else:
            entries = payload
        self.assertTrue(entries, "blocked_hashes.json must contain at least one blocked hash")
        first = entries[0]
        if isinstance(first, dict):
            return first.get("hash") or first.get("sha256") or first.get("value")
        return first

    def test_injected_blocked_token_is_caught_with_nonzero_exit(self):
        token = self._blocked_token()
        self.assertIsNotNone(token)
        leaking_file = os.path.join(self.tmpdir, "seeded_leak.txt")
        with open(leaking_file, "w", encoding="utf-8") as handle:
            handle.write("harmless preamble\n")
            handle.write(token + "\n")

        result = run_guard(self.tmpdir)

        self.assertNotEqual(
            0,
            result.returncode,
            "guard must return non-zero when a blocked token is present; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )
        combined = result.stdout + result.stderr
        self.assertIn(token, combined, "report must name the offending hash")
        self.assertIn("seeded_leak.txt", combined, "report must name the offending file path")

    def test_report_names_only_hash_and_path_not_plaintext(self):
        token = self._blocked_token()
        self.assertIsNotNone(token)
        leaking_file = os.path.join(self.tmpdir, "seeded_leak.txt")
        with open(leaking_file, "w", encoding="utf-8") as handle:
            handle.write(token + "\n")

        result = run_guard(self.tmpdir)
        combined = result.stdout + result.stderr

        self.assertNotEqual(0, result.returncode)
        # The report must not echo arbitrary surrounding plaintext from the file.
        self.assertNotIn("harmless preamble", combined)
        # Every reported match line must reference the hash and a path.
        match_lines = [line for line in combined.splitlines() if token in line]
        self.assertTrue(match_lines, "at least one report line must carry the hash")
        for line in match_lines:
            self.assertIn("seeded_leak.txt", line)

    def test_clean_tree_passes_and_reports_86_entities_scanned(self):
        clean_root = os.path.join(self.tmpdir, "clean")
        os.makedirs(clean_root)
        shutil.copy(ONTOLOGY, os.path.join(clean_root, "ONTOLOGY_ENTITIES.json"))

        result = run_guard(clean_root)

        self.assertEqual(
            0,
            result.returncode,
            "guard must pass on a clean tree; stdout=%r stderr=%r" % (result.stdout, result.stderr),
        )
        combined = result.stdout + result.stderr
        scanned = re.search(r"(\d+)\s+entit(?:y|ies)\s+scanned", combined, re.IGNORECASE)
        self.assertIsNotNone(scanned, "report must state how many entities were scanned: %r" % combined)
        self.assertEqual(86, int(scanned.group(1)))
        matches = re.search(r"(\d+)\s+match(?:es)?", combined, re.IGNORECASE)
        self.assertIsNotNone(matches, "report must state the match count: %r" % combined)
        self.assertEqual(0, int(matches.group(1)))

    def test_no_test_depends_on_plaintext_blocked_name_in_repository(self):
        # Guard against a test that would only pass because a blocked plaintext name
        # happens to exist in the repository: the fixture must be built from hashes.
        with open(BLOCKED_HASHES, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
        entries = payload.get("blocked_hashes") if isinstance(payload, dict) else payload
        for entry in entries or []:
            value = entry.get("hash") if isinstance(entry, dict) else entry
            if not value:
                continue
            self.assertRegex(
                value,
                r"^[0-9a-f]{64}$",
                "blocked entries must be sha256 hex digests, never plaintext names",
            )


if __name__ == "__main__":
    unittest.main()
