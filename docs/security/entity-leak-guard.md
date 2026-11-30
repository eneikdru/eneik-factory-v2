# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner that detects blocked entity
names in repository artifacts without ever storing or printing those names in
plaintext.

## Design

- The blocklist (`BLOCKED_DIGESTS` in `tools/entity_leak_guard.py`) contains
  only salted SHA-256 hex digests. No plaintext entity names are committed.
- Candidate tokens are extracted per line and hashed with the same salt; a
  match reports the file and line number and prints only a digest prefix.
- A missing scan target is a hard failure (exit code 2), never a silent pass.

## Usage

```bash
python tools/entity_leak_guard.py .
python tools/entity_leak_guard.py --hash-name '<name>'   # produce a digest
```

The salt defaults to the `ENTITY_LEAK_GUARD_SALT` environment variable, falling
back to a built-in constant for reproducible local runs.

## Verification

```bash
python -m unittest tools/test_entity_leak_guard.py -v
```

Expected: all tests pass; the guard exits 0 on a clean tree and 1 when a
blocked token is present.
