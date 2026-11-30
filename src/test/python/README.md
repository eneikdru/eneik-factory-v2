# Leak-guard QA pyramid

Role: BARCAN-TAG-06 (QA Automation).

This directory holds the automated verification for the anonymisation
leak-guard slice. The pyramid is intentionally small and layered:

| Layer | File | What it falsifies |
|-------|------|-------------------|
| Unit | `test_entity_leak_guard_unit.py` | salted digest comparison, malformed blocked-hash lines, exit-code mapping, injected-token falsification |
| Integration | `test_entity_leak_guard_integration.py` | registry + audit integration: seeded blocked token yields a blocked outcome, clean tree yields an allowed one |
| End-to-end | `test_entity_leak_guard_e2e.py` | the real runner aborts before commit and reports file + line without printing the blocked value |

## Verification command

```
python -m unittest discover -s src/test/python -p 'test_*.py' -v
```

All nondeterministic inputs (salt, fixture paths) are injected with fixed
values, so every test is deterministic. No generated artifacts are written
into the repository: fixture trees live in temporary directories and are
removed on teardown.
