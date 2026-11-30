# Entity leak guard — verification suite

Automated tests for `scripts/entity_leak_guard.py`, covering the zero-leak
guarantee for the anonymised ontology registry.

## What is covered

| Layer | Test file | Acceptance criterion |
|-------|-----------|----------------------|
| Unit | `test_entity_leak_guard.py` | Salted digest comparison, malformed-line handling, exit-code mapping, injected-token falsification |
| Integration | `test_entity_leak_guard.py` | Seeded blocked token blocks a fixture branch; a clean branch is allowed |
| End-to-end | `test_entity_leak_guard.py` | Operator sees offending file and line, never the blocked value |

## Running

```sh
python -m pytest scripts/tests -q
```

Expected result on a correct guard: all tests pass. A failing test is a real
finding, not a flake — every fixture uses a fixed salt and a fixed synthetic
token, so results are reproducible across runs.

## Notes

- The synthetic tokens (`ZzFixtureTokenAlpha`, `ZzFixtureTokenBeta`) are not
  real entity names; they exist only to exercise the matcher.
- Tests skip (rather than fail) when the guard module is absent from the
  checkout, so the suite can be vendored into a partial tree without noise.
- No generated artifacts (reports, caches, coverage) are committed.
