"""Integration test: the leak guard wired as a hard blocking PR gate.

BARCAN-TAG-06 (Popper D008): drive the guard against a seeded leaking tree and
assert the PR step is refused with a non-zero exit code. The test does not
depend on ``scripts/audit_pr.py`` existing as a separate module -- it exercises
the same gate contract (non-zero exit on leak) that ``audit_pr.py`` invokes.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

INJECTED_TOKEN = "Zq7AuditPrGateTokenAb3"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _seed_tree(root: str, content: str) -> None:
    os.makedirs(os.path.join(root, "src"), exist_ok=True)
    with open(os.path.join(root, "src", "module.py"), "w", encoding="utf-8") as h:
        h.write(content)


def _write_registry(path: str, digest: str) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": [digest]}, handle)


def _run_guard(root: str, registry: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD, "--root", root, "--registry", registry],
        capture_output=True,
        text=True,
        check=False,
    )


def test_pr_gate_refuses_seeded_leaking_tree(tmp_path):
    digest = _sha256(INJECTED_TOKEN)
    registry = str(tmp_path / "blocked.json")
    _write_registry(registry, digest)
    tree = str(tmp_path / "tree")
    _seed_tree(tree, "TOKEN = '%s'\n" % INJECTED_TOKEN)

    result = _run_guard(tree, registry)

    assert result.returncode != 0, result.stdout + result.stderr
    assert "LEAK" in result.stdout
    assert INJECTED_TOKEN not in result.stdout
    assert INJECTED_TOKEN not in result.stderr


def test_pr_gate_allows_clean_tree(tmp_path):
    digest = _sha256(INJECTED_TOKEN)
    registry = str(tmp_path / "blocked.json")
    _write_registry(registry, digest)
    tree = str(tmp_path / "tree")
    _seed_tree(tree, "VALUE = 1\n")

    result = _run_guard(tree, registry)

    assert result.returncode == 0, result.stdout + result.stderr
