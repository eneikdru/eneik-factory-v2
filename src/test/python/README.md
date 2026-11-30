# Leak-guard QA pyramid

BARCAN-TAG-06 verification for the anonymisation leak-guard gate.

## Layers

- `test_entity_leak_guard_unit.py` — pure hashing/matching logic: salted digest
  comparison, malformed-line handling, exit-code mapping, and the
  injected-token falsification case.
- `test_entity_leak_guard_integration.py` — registry + audit wiring: a fixture
  branch with a seeded blocked token produces a blocked outcome; a clean branch
  produces an allowed one.
- `test_entity_leak_guard_e2e.py` — operator journey: the local verification
  runner aborts before commit and reports the offending file and line without
  printing the blocked value.

## Verification command

```
python -m pytest src/test/python -q
```

All tests are deterministic: no wall-clock, RNG, or generated id feeds any
asserted value. No generated artifacts (reports, caches) are committed.
