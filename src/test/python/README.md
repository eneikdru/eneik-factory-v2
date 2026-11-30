# Leak-guard QA pyramid

These tests verify the anonymisation registry and the leak-guard gate.

## Verification command

```
python -m unittest discover -s src/test/python -p 'test_*.py' -v
```

## Pyramid

- `test_entity_leak_guard_unit.py` — pure hashing/matching logic, malformed-line
  handling, exit-code mapping, injected-token falsification.
- `test_entity_leak_guard_integration.py` — registry + audit integration: a
  seeded blocked token yields a BLOCKED outcome, a clean tree yields ALLOWED.
- `test_entity_leak_guard_e2e.py` — the local verification runner is executed as
  a real subprocess against a temporary git repository; a leak aborts the run
  before any commit and reports file and line without printing the blocked value.

All fixtures use a fixed salt and fixed bytes; no test depends on wall-clock
or RNG, so outcomes are reproducible.
