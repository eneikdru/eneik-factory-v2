# Leak-guard QA pyramid

Tests for `scripts/entity_leak_guard.py` and the local verification runner
`scripts/verify_no_leak.py`.

## Layers

| Layer | File | What it proves |
|-------|------|----------------|
| Unit | `test_entity_leak_guard_unit.py` | Pure hashing, registry validation, token extraction, exit-code mapping, and the injected-token falsification case. |
| Integration | `test_entity_leak_guard_integration.py` | A real fixture tree with a seeded blocked token is blocked; a clean tree is allowed. |
| End-to-end | `test_entity_leak_guard_e2e.py` | The operator runner aborts before commit and prints path + line without the blocked value. |

## Run

```bash
python -m pytest scripts/tests -q
```

All fixtures are deterministic: no clock, no randomness, no network. The
blocked token used in tests is a fixed literal, so a failure is always
reproducible.
