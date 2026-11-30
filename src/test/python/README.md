# Entity Leak Guard — QA Test Suite

Role: BARCAN-TAG-06 (QA Automation).

This suite demonstrates the zero-leak guarantee for the entity leak guard
(`scripts/entity_leak_guard.py`) rather than asserting it.

## Coverage

- **Unit** — salted digest comparison (determinism, salt dependence,
  constant-time rejection), malformed-line handling, exit-code mapping.
- **Falsification** — an injected token is actively planted and the guard
  must catch it (Popper severe test).
- **Integration** — fixture branches: a seeded blocked token yields a
  `BLOCKED` outcome; a clean branch yields `ALLOWED`.
- **End-to-end** — the local verification runner aborts before commit and
  reports the offending file and line without printing the blocked value.

## Running

```bash
python -m pytest src/test/python -q
```

All fixtures use fixed tokens and a fixed salt; no test depends on wall-clock
or random state, so results are reproducible on any commit.
