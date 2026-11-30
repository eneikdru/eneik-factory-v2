"""Integration tests: registry + guard + audit/PR verdict mapping."""

import os
import tempfile
import unittest

from anonymisation.audit import VERDICT_ALLOWED, VERDICT_BLOCKED, verdict_for
from anonymisation.leak_guard import GuardResult, digest_token, load_blocked_digests, scan_text

SALT = "integration-salt"


def _scan_branch(files, blocked_tokens):
    digests = {digest_token(t, SALT) for t in blocked_tokens}
    result = GuardResult()
    for name, text in files.items():
        result.findings.extend(scan_text(name, text, digests, SALT))
    return result


class AuditIntegrationTest(unittest.TestCase):
    def test_seeded_blocked_token_blocks_pr(self):
        result = _scan_branch({"src/app.py": "value = 'leaked-token'"}, ["leaked-token"])
        verdict = verdict_for(result)
        self.assertEqual(verdict.verdict, VERDICT_BLOCKED)
        self.assertIn("src/app.py:1", verdict.offending)

    def test_clean_branch_allows_pr(self):
        result = _scan_branch({"src/app.py": "value = 'safe'"}, ["leaked-token"])
        verdict = verdict_for(result)
        self.assertEqual(verdict.verdict, VERDICT_ALLOWED)
        self.assertEqual(verdict.offending, [])

    def test_malformed_blocked_file_blocks_pr(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "blocked.txt")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("one two\n")
            with open(path, "r", encoding="utf-8") as handle:
                _, malformed = load_blocked_digests(handle, SALT)
        verdict = verdict_for(GuardResult(malformed_lines=malformed))
        self.assertEqual(verdict.verdict, VERDICT_BLOCKED)


if __name__ == "__main__":
    unittest.main()
