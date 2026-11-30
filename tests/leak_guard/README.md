# Leak-guard test suite (BARCAN-TAG-06)

Verifies the zero-leak guarantee of `scripts/entity_leak_guard.py` at three
levels of the test pyramid:

| File | Level | What it proves |
|------|-------|----------------|
| `test_entity_leak_guard.py` | unit | salted digest comparison, malformed-line handling, exit-code mapping, injected-token falsification |
| `test_leak_guard_integration.py` | integration | a seeded blocked token blocks the PR outcome; a clean branch allows it |
| `test_leak_guard_e2e.py` | end-to-end | the runner aborts before commit and reports file/line without printing the blocked value |

## Run

```bash
python -m pytest tests/leak_guard -q
```

No generated artifacts (reports, caches, coverage) are committed; pytest's
`.pytest_cache` and `__pycache__` are ignored via `tests/leak_guard/.gitignore`.
