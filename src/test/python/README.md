# Leak-guard QA pyramid

BARCAN-TAG-06 verification slice for the anonymisation / leak-guard gate.

## Layers

| Layer | File | What it falsifies |
|-------|------|-------------------|
| Unit | `test_entity_leak_guard_unit.py` | Salted digest comparison, malformed-line handling, exit-code mapping, injected-token detection |
| Integration | `test_entity_leak_guard_integration.py` | Registry + audit gate: seeded blocked token -> BLOCKED, clean branch -> ALLOWED, fail-closed on missing config |
| E2E | `test_entity_leak_guard_e2e.py` | Operator journey: runner aborts before commit, prints file+line, never prints the blocked value |

## Run

```bash
python -m pytest src/test/python -q
```

No generated artifacts (reports, caches, coverage) are committed; `__pycache__`
and `.pytest_cache` are ignored by the nested `.gitignore` in this directory.
