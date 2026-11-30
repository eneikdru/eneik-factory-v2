"""Falsification tests for the blind SHA-256 entity leak guard.

These tests prove the acceptance criteria for BARCAN-TAG-07:
  * an injected blocked token makes the guard exit non-zero and report only
    file path, line number and hash prefix;
  * a clean tree exits zero and reports how many files and hashes were
    compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name;
  * code, prompts, logs and context bundles are all covered by the same
    single implementation.

No real blocked name is ever committed: the tests hash a synthetic token at
runtime and write only its digest into a temporary registry.
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import sys
from contextlib import redirect_stderr, redirect_stdout

import pytest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


SYNTHETIC_TOKEN = "ZzqSyntheticBlockedToken42"


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: str, digests) -> str:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def _run(argv):
    """Run main() capturing stdout/stderr; return (code, out, err)."""

    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


@pytest.fixture()
 def _unused():
    yield


def test_injected_token_is_detected_and_reported_blindly(tmp_path):
    registry = _write_registry(
        str(tmp_path / "blocked.json"), [_digest(SYNTHETIC_TOKEN)]
    )
    target = tmp_path / "leak.py"
    target.write_text(
        "clean line\nvalue = '%s'\n" % SYNTHETIC_TOKEN, encoding="utf-8"
    )

    code, out, err = _run(
        ["--root", str(tmp_path), "--registry", registry]
    )

    assert code == 1, "guard must exit non-zero on a leak"
    assert "LEAK" in out
    assert "leak.py:2" in out
    assert _digest(SYNTHETIC_TOKEN)[: guard.HASH_PREFIX_LEN] in out
    # Blindness: the plaintext token must never appear in output.
    assert SYNTHETIC_TOKEN not in out
    assert SYNTHETIC_TOKEN not in err


def test_clean_tree_exits_zero_with_counts(tmp_path):
    registry = _write_registry(
        str(tmp_path / "blocked.json"), [_digest(SYNTHETIC_TOKEN)]
    )
    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    code, out, err = _run(
        ["--root", str(tmp_path), "--registry", registry]
    )

    assert code == 0, "clean tree must exit zero"
    assert "result: CLEAN" in out
    assert "compared" in out
    assert "files" in out
    assert SYNTHETIC_TOKEN not in out
    assert SYNTHETIC_TOKEN not in err


def test_json_report_contains_no_plaintext(tmp_path):
    registry = _write_registry(
        str(tmp_path / "blocked.json"), [_digest(SYNTHETIC_TOKEN)]
    )
    (tmp_path / "leak.md").write_text(
        "context bundle: %s\n" % SYNTHETIC_TOKEN, encoding="utf-8"
    )

    code, out, _ = _run(
        ["--root", str(tmp_path), "--registry", registry, "--json"]
    )

    assert code == 1
    payload = json.loads(out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["path"].endswith("leak.md")
    assert payload["matches"][0]["line"] == 1
    assert SYNTHETIC_TOKEN not in out


def test_all_surfaces_share_one_implementation(tmp_path):
    """Code, prompts, logs and context bundles are all scanned."""

    registry = _write_registry(
        str(tmp_path / "blocked.json"), [_digest(SYNTHETIC_TOKEN)]
    )
    surfaces = {
        "code.py": "x = '%s'\n" % SYNTHETIC_TOKEN,
        "prompt.prompt": "prompt %s\n" % SYNTHETIC_TOKEN,
        "run.log": "log %s\n" % SYNTHETIC_TOKEN,
        "bundle.json": json.dumps({"ctx": SYNTHETIC_TOKEN}),
    }
    for name, body in surfaces.items():
        (tmp_path / name).write_text(body, encoding="utf-8")

    report = guard.scan(str(tmp_path), {_digest(SYNTHETIC_TOKEN)})
    matched = {os.path.basename(m.path) for m in report.matches}

    assert matched == set(surfaces), (
        "every surface must be covered by the same scan: %r" % matched
    )


def test_registry_rejects_plaintext_entries(tmp_path):
    registry = _write_registry(
        str(tmp_path / "blocked.json"), [SYNTHETIC_TOKEN]
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry)


def test_guard_source_contains_no_plaintext_token():
    source_path = os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "entity_leak_guard.py"
    )
    with open(source_path, "r", encoding="utf-8") as handle:
        source = handle.read()
    assert SYNTHETIC_TOKEN not in source
