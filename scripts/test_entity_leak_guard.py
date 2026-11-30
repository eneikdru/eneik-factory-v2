#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

Every assertion is expressed in terms of exit codes, counts and hash
prefixes. No test ever embeds or asserts on a plaintext blocked name, so
this file cannot itself become the leak it is meant to detect
(BARCAN-TAG-07: the guard must never hold or print a real name).

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# A synthetic token used only inside the test. It is not a real blocked name;
# it exists so the test can prove the guard matches a digest without the test
# ever needing to know a real name.
SYNTHETIC_TOKEN = "zzq-synthetic-leak-probe-7f3a"


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: str, digests) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


def _run(root: str, registry: str, extra=None):
    argv = [
        sys.executable,
        GUARD,
        "--root",
        root,
        "--registry",
        registry,
    ]
    if extra:
        argv.extend(extra)
    return subprocess.run(
        argv,
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_token_exits_nonzero_and_reports_only_metadata(tmp_path):
    """AC1: injected blocked token -> non-zero exit, path/line/hash only."""

    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_digest(SYNTHETIC_TOKEN)])

    tree = tmp_path / "tree"
    tree.mkdir()
    target = tree / "leaky.py"
    target.write_text(
        "# harmless preamble\nvalue = '%s'\n" % SYNTHETIC_TOKEN,
        encoding="utf-8",
    )

    result = _run(str(tree), str(registry))

    assert result.returncode == 1, result.stderr
    combined = result.stdout + result.stderr
    assert "LEAK" in combined
    assert "leaky.py" in combined
    assert ":2" in combined
    assert _digest(SYNTHETIC_TOKEN)[:12] in combined
    # The guard must never echo the plaintext it matched.
    assert SYNTHETIC_TOKEN not in combined


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    """AC2: clean tree -> exit 0 and a report stating files and hashes."""

    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_digest(SYNTHETIC_TOKEN)])

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    (tree / "clean.md").write_text("# notes\n", encoding="utf-8")

    result = _run(str(tree), str(registry))

    assert result.returncode == 0, result.stderr
    assert "result: CLEAN" in result.stdout
    assert "compared" in result.stdout
    assert "across 2 files" in result.stdout
    assert "against 1 blocked hashes" in result.stdout


def test_guard_source_and_output_contain_no_plaintext(tmp_path):
    """AC3: guard source, stdout and log output carry hashes/paths only."""

    with open(GUARD, "r", encoding="utf-8") as handle:
        source = handle.read()
    assert SYNTHETIC_TOKEN not in source

    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_digest(SYNTHETIC_TOKEN)])

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leaky.log").write_text(SYNTHETIC_TOKEN + "\n", encoding="utf-8")

    result = _run(str(tree), str(registry))
    combined = result.stdout + result.stderr
    assert result.returncode == 1
    assert SYNTHETIC_TOKEN not in combined


def test_single_implementation_covers_all_surfaces(tmp_path):
    """AC4: code, prompts, logs and context bundles share one walk."""

    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_digest(SYNTHETIC_TOKEN)])

    tree = tmp_path / "tree"
    tree.mkdir()
    surfaces = {
        "code.py": SYNTHETIC_TOKEN,
        "prompt.prompt": SYNTHETIC_TOKEN,
        "run.log": SYNTHETIC_TOKEN,
        "bundle.json": json.dumps({"context": SYNTHETIC_TOKEN}),
    }
    for name, body in surfaces.items():
        (tree / name).write_text(body + "\n", encoding="utf-8")

    result = _run(str(tree), str(registry))

    assert result.returncode == 1, result.stderr
    for name in surfaces:
        assert name in result.stdout, "surface not covered: %s" % name
    assert SYNTHETIC_TOKEN not in result.stdout + result.stderr


def test_registry_rejects_plaintext_entries(tmp_path):
    """A registry holding a plaintext name must fail closed (exit 2)."""

    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [SYNTHETIC_TOKEN])

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    result = _run(str(tree), str(registry))

    assert result.returncode == 2
    assert SYNTHETIC_TOKEN not in result.stdout + result.stderr


def test_missing_registry_fails_closed(tmp_path):
    """A missing registry must not silently pass the gate."""

    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    result = _run(str(tree), str(tmp_path / "absent.json"))

    assert result.returncode == 2


if __name__ == "__main__":
    sys.exit(pytest.main([__file__, "-q"]))
