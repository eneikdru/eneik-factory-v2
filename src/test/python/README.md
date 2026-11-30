# Python QA tests

Deterministic `unittest` suites for the repository's Python tooling.

## Entity leak guard

`test_entity_leak_guard.py` verifies `scripts/entity_leak_guard.py`:

- unit: salted digest comparison, malformed blocked-hash input, exit-code mapping;
- falsification: a token injected into scanned text must be detected;
- integration: a fixture tree seeded with a blocked token is rejected, a clean tree is allowed;
- end-to-end: the offending file is named while the blocked value is never printed.

Run from the repository root:

```
python -m unittest discover -s src/test/python -p 'test_*.py' -v
```

No generated artifacts are produced by these tests.
