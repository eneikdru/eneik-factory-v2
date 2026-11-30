# Entity Leak Guard — QA Verification Suite

Role: **BARCAN-TAG-06** (empirical verifier).

This suite demonstrates the zero-leak guarantee of `scripts/entity_leak_guard.py`
rather than asserting it. It is organised as a test pyramid:

| Layer | File | What it proves |
|-------|------|----------------|
| Unit | `test_entity_leak_guard.py` | Salted digest comparison, malformed-line handling, exit-code mapping (0/1/2), and the injected-token falsification case. |
| Integration | `test_entity_leak_guard.py` | A seeded blocked token produces a blocked outcome; a clean tree produces an allowed outcome; `.eneik/` is not scanned. |
| End-to-end | `test_entity_leak_guard.py` | The local verification runner aborts before commit and shows the offending file and line without printing the blocked value. |

## Verification command

```bash
python -m pytest src/test/python -q
```

Expected result: all tests pass, exit code 0.

## Design notes

* The suite imports the **real** guard module; no hashing or matching logic is
  re-implemented in the tests.
* The injected token is a fixed synthetic string. Its digest is computed at
  import time from that same string, so the fixture is reproducible and does
  not depend on a clock, a random source or a generated id.
* The suite asserts that the plaintext token never appears in stdout, stderr or
  the JSON report — a guard that detects a leak but echoes the value has failed
  its own contract.
* No generated artifacts (reports, coverage, caches) are committed; pytest
  caches are ignored via the nested `.gitignore` in this directory.
