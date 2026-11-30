# Leak-guard test suite (BARCAN-TAG-06)

QA pyramid for the anonymisation / leak-guard gate.

## Layers

- **Unit** (`test_entity_leak_guard_unit.py`) — pure hashing and matching logic:
  salted digest determinism, salt/token sensitivity, malformed-line handling,
  exit-code mapping, and the injected-token falsification case.
- **Integration** (`test_entity_leak_guard_integration.py`) — registry + audit
  integration: a fixture repository with a seeded blocked token yields a
  blocked outcome; a clean repository yields an allowed one.
- **End-to-end** (same file, `test_e2e_*`) — the operator journey through the
  CLI runner: a leak aborts before commit and reports the offending file and
  line without printing the blocked value.

## Verification command

```
python -m pytest scripts/tests -q
```

All nondeterministic inputs (salt, blocked-token set) are injected with fixed
values so every test is reproducible. No generated artifacts are committed;
fixtures are created under pytest's `tmp_path`.
