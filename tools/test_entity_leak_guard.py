#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the acceptance criteria:
  * an injected blocked token makes the guard exit non-zero and report only
    file path, line number and hash prefix;
  * a clean tree makes the guard exit zero and report counts;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name;
  * code, prompts, logs and context bundles are covered by the same single
    implementation.
"""

from __future__ import annotations

import hashlib
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402


BLOCKED_NAME = "ZephyrionQuasar"
BLOCKED_HASH = hashlib.sha256(BLOCKED_NAME.encode("utf-8")).hexdigest()


def _write_blocklist(root: Path) -> Path:
    path = root / "tools" / "entity_leak_blocklist.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"blocked_hashes": [BLOCKED_HASH]}), encoding="utf-8")
    return path


def _run_guard(root: Path, blocklist: Path, surfaces):
    argv = ["--root", str(root), "--blocklist", str(blocklist)]
    for surface in surfaces:
        argv.extend(["--surface", surface])
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


class EntityLeakGuardTest(unittest.TestCase):
    def test_injected_token_fails_and_reports_only_hash_prefix(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = _write_blocklist(root)
            target = root / "src" / "leak.txt"
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(f"harmless line\nvalue = {BLOCKED_NAME}\n", encoding="utf-8")

            code, out, err = _run_guard(root, blocklist, ["src"])

            self.assertEqual(code, 1)
            combined = out + err
            self.assertNotIn(BLOCKED_NAME, combined)
            self.assertIn("src/leak.txt:2:", out)
            self.assertIn(BLOCKED_HASH[: guard.HASH_PREFIX_LEN], out)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = _write_blocklist(root)
            clean = root / "src" / "clean.txt"
            clean.parent.mkdir(parents=True, exist_ok=True)
            clean.write_text("nothing to see here\n", encoding="utf-8")

            code, out, err = _run_guard(root, blocklist, ["src"])

            self.assertEqual(code, 0)
            self.assertIn("1 file(s) scanned", out)
            self.assertIn("1 hash(es) compared", out)
            self.assertIn("0 matches", out)
            self.assertEqual(err, "")

    def test_all_surfaces_covered_by_single_implementation(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = _write_blocklist(root)
            for surface in ("src", "prompts", "logs", "context"):
                target = root / surface / "artifact.txt"
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(f"{BLOCKED_NAME}\n", encoding="utf-8")

            code, out, err = _run_guard(root, blocklist, ["src", "prompts", "logs", "context"])

            self.assertEqual(code, 1)
            for surface in ("src", "prompts", "logs", "context"):
                self.assertIn(f"{surface}/artifact.txt:1:", out)
            self.assertNotIn(BLOCKED_NAME, out + err)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source = Path(guard.__file__).read_text(encoding="utf-8")
        self.assertNotIn(BLOCKED_NAME, source)
        self.assertNotIn(BLOCKED_HASH, source)

    def test_guard_never_prints_plaintext_from_plaintext_blocklist(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blocklist = root / "tools" / "entity_leak_blocklist.json"
            blocklist.parent.mkdir(parents=True, exist_ok=True)
            blocklist.write_text(json.dumps([BLOCKED_NAME]), encoding="utf-8")
            target = root / "src" / "leak.txt"
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(f"{BLOCKED_NAME}\n", encoding="utf-8")

            code, out, err = _run_guard(root, blocklist, ["src"])

            self.assertEqual(code, 1)
            self.assertNotIn(BLOCKED_NAME, out + err)
            self.assertIn(BLOCKED_HASH[: guard.HASH_PREFIX_LEN], out)

    def test_missing_blocklist_is_configuration_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            code, out, err = _run_guard(root, root / "tools" / "missing.json", ["src"])
            self.assertEqual(code, 2)
            self.assertIn("configuration error", err)


if __name__ == "__main__":
    unittest.main()
