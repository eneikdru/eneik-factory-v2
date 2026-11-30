# Leak-guard test suite

QA coverage for the anonymisation registry and the entity leak-guard gate
(`scripts/entity_leak_guard.py`).

## What is covered

| Layer | File | Acceptance criterion |
|-------|------|----------------------|
| Unit | `test_entity_leak_guard_unit.py` | salted digest comparison, malformed-line handling, exit-code mapping, injected-token falsification |
| Integration | `test_entity_leak_guard_integration.py` | seeded blocked token blocks a fixture branch; clean branch is allowed |
| End-to-end | `test_entity_leak_guard_integration.py` | local runner aborts before commit and reports file/line without printing the blocked value |

## Running

```bash
python -m pytest tests/leak_guard -q
```

All fixtures are created under pytest's `tmp_path`; no generated artifact is
written into the repository working tree.

## Determinism

Every test uses a fixed salt (`fixed-test-salt` / `integration-fixed-salt`) and
fixed token constants. There is no wall-clock, random, or network input, so a
result is reproducible on any machine.
