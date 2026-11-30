# Python guard tests

Falsification and regression tests for `scripts/entity_leak_guard.py`.

Run:

```
python3 -m unittest discover -s src/test/python -p 'test_*.py' -v
```

These tests deliberately inject a synthetic blocked token into a temporary
tree and assert the guard exits non-zero and reports only the hash prefix and
file path. No test depends on a plaintext blocked name existing inside the
repository.
