# Python verification suite

Falsification and regression tests for the Python-side gates that are not
covered by the JVM test suite.

## What is covered

`test_entity_leak_guard.py` exercises `scripts/entity_leak_guard.py`:

* **Unit** — SHA-256 hashing, registry loading and validation (a registry
  holding a plaintext name is refused), candidate token extraction, and the
  per-line hash comparison that produces a match.
* **Integration** — the real CLI entry point is driven against a seeded tree
  containing an injected blocked token. The test asserts a non-zero exit code
  and a report that names only the hash prefix and the file path.
* **Regression** — a clean tree passes with exit code 0, skipped directories
  are not scanned, and the committed registry contains digests only.

## No plaintext blocked names

Every blocked token used by the suite is synthesised at runtime inside the
test. Only its SHA-256 digest is written to a temporary registry. The
repository therefore never contains a plaintext blocked name that a test
depends on.

## Running

```bash
python3 -m pytest src/test/python -q
```

Expected result: all tests pass, exit code 0.
