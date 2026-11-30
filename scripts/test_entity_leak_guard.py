"""Falsification tests for the blind SHA-256 leak guard.

Run with: python -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402

GUARD_SCRIPT = Path(__file__).resolve().parent / "entity_leak_guard.py"

# A synthetic blocked name used only inside this test. It is never written to
# the repository manifest; the test builds its own manifest in a tmp_path.
BLOCKED_NAME = "ZzSyntheticBlockedName42"


def _write_manifest(tmp_path: Path, names: list[str]) -> Path:
    manifest = tmp_path / "blocked.json"
    manifest.write_text(
        json.dumps({"blocked_sha256": [guard.sha256_hex(n) for n in names]}),
        encoding="utf-8",
    )
    return manifest


def test_injected_token_is_detected_with_path_line_and_hash_prefix(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [BLOCKED_NAME])
    target = tmp_path / "leaky.txt"
    target.write_text("clean line\nprefix " + BLOCKED_NAME + " suffix\n", encoding="utf-8")

    report = guard.scan(targets=[str(target)], manifest_path=manifest)

    assert not report.clean
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == str(target)
    assert match.line == 2
    assert match.hash_prefix == guard.sha256_hex(BLOCKED_NAME)[: guard.HASH_PREFIX_LEN]


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [BLOCKED_NAME])
    target = tmp_path / "clean.txt"
    target.write_text("nothing to see here\n", encoding="utf-8")

    report = guard.scan(targets=[str(target)], manifest_path=manifest)

    assert report.clean
    assert report.files_scanned == 1
    assert report.hashes_compared == 4
    assert "files scanned: 1" in report.render()
    assert "hashes compared: 4" in report.render()


def test_report_never_contains_plaintext_blocked_name(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [BLOCKED_NAME])
    target = tmp_path / "leaky.txt"
    target.write_text(BLOCKED_NAME + "\n", encoding="utf-8")

    report = guard.scan(targets=[str(target)], manifest_path=manifest)
    rendered = report.render()

    assert BLOCKED_NAME not in rendered
    assert guard.sha256_hex(BLOCKED_NAME)[: guard.HASH_PREFIX_LEN] in rendered


def test_manifest_rejects_plaintext_entries(tmp_path: Path) -> None:
    manifest = tmp_path / "bad.json"
    manifest.write_text(json.dumps({"blocked_sha256": [BLOCKED_NAME]}), encoding="utf-8")

    with pytest.raises(guard.ManifestError):
        guard.load_blocked_hashes(manifest)


def test_single_implementation_covers_all_surfaces(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [BLOCKED_NAME])
    surfaces = {
        "code": "src/module.py",
        "prompt": "prompts/agent.md",
        "log": "logs/run.log",
        "context": "context/bundle.json",
    }
    for relative in surfaces.values():
        path = tmp_path / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("harmless\n", encoding="utf-8")
    leaky = tmp_path / surfaces["log"]
    leaky.write_text("event=" + BLOCKED_NAME + "\n", encoding="utf-8")

    report = guard.scan(targets=[str(tmp_path)], manifest_path=manifest)

    assert report.files_scanned == len(surfaces)
    assert [m.path for m in report.matches] == [str(leaky)]


def test_cli_exits_non_zero_on_leak(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [BLOCKED_NAME])
    target = tmp_path / "leaky.txt"
    target.write_text(BLOCKED_NAME + "\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(GUARD_SCRIPT), str(target), "--manifest", str(manifest)],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 1
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr
    assert str(target) in result.stdout


def test_cli_exits_zero_on_clean_tree(tmp_path: Path) -> None:
    manifest = _write_manifest(tmp_path, [BLOCKED_NAME])
    target = tmp_path / "clean.txt"
    target.write_text("harmless\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(GUARD_SCRIPT), str(target), "--manifest", str(manifest)],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0
    assert "files scanned: 1" in result.stdout
    assert "hashes compared: 1" in result.stdout
