# Entity Leak Guard — QA Pyramid

Automated verification for the blind SHA-256 leak guard
(`scripts/entity_leak_guard.py`). The suite demonstrates the zero-leak
guarantee rather than asserting it.

## Layers

| Layer | File | What it proves |
|-------|------|----------------|
| Unit | `test_unit_hashing.py` | Salted digest comparison, malformed-line handling, exit-code mapping, injected-token falsification. |
| Integration | `test_integration_registry_audit.py` | A fixture branch with a seeded blocked token yields a BLOCKED PR outcome; a clean branch yields ALLOWED. |
| End-to-end | `test_e2e_operator_journey.py` | The operator runner aborts before commit, names the offending file and line, and never prints the blocked value. |

## Verification command

```bash
python -m pytest tests/entity_leak_guard -q
```

Expected result: all tests pass. No generated artifacts (caches, reports,
coverage data) are committed; `tests/entity_leak_guard/.gitignore` keeps them
out of the tree.

## Determinism

The salt, the injected token and every blocked digest are fixed constants in
`conftest.py`. Temporary trees are created per test by pytest. No test depends
on wall-clock time, randomness, or the host environment.
