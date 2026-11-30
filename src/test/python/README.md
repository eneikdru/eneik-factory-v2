# Python test suite

Falsification and regression tests for the repository's Python tooling
(currently `scripts/entity_leak_guard.py`).

## Running

From the repository root:

```bash
python3 -m unittest discover -s src/test/python -p 'test_*.py' -v
```

## Conventions

- No plaintext blocked name is ever committed. Fixtures generate a token at
  runtime, hash it, and write only the SHA-256 digest into a temporary
  registry file.
- Every PASS assertion is backed by a real execution of the guard (in-process
  `main()` or a real subprocess), never by a mock.
- All inputs are deterministic: fixed strings, fixed temporary directories,
  no randomness and no wall-clock dependence.
- Generated artifacts (temporary trees, reports) live under `tempfile`
  directories and are never committed.
