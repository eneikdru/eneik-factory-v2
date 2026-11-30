# Entity Leak Guard — QA Pyramid

This directory contains the automated verification pyramid for the anonymisation
registry and the entity leak-guard gate (BARCAN-TAG-06).

## Layers

| Layer | File | Covers |
|-------|------|--------|
| Unit | `test_entity_leak_guard_unit.py` | salted digest comparison, malformed-line handling, exit-code mapping, injected-token falsification |
| Integration | `test_entity_leak_guard_integration.py` | registry + audit gate: seeded blocked token -> BLOCKED, clean branch -> ALLOWED |
| End-to-end | `test_entity_leak_guard_e2e.py` | operator journey: run aborts before commit, reports file:line, never prints the blocked value |

## Verification command

```
python -m unittest discover -s src/test/python -p 'test_entity_leak_guard_*.py' -v
```

All tests use a fixed salt and temporary directories, so results are
deterministic and reproducible. No generated artifacts are written into the
repository.
