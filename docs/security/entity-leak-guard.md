# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in repository artefacts without ever loading, holding or printing a
plaintext blocked name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` holds only SHA-256 digests of the
   blocked names. Plaintext names never appear in the repository.
2. `scripts/entity_leak_guard.py` extracts candidate tokens from every scanned
   artefact, hashes each token with SHA-256, and compares the digest against the
   blocked set.
3. A match is reported as `LEAK <path>:<line> sha256:<hash-prefix>`. The
   plaintext token is never printed.

## Surfaces covered

A single implementation covers every surface: source code, prompts, logs and
context bundles. The default target list is `src`, `scripts`, `docs`,
`frontend/src` and `src/main/resources`; additional targets can be passed as
positional arguments.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree, no blocked digest matched |
| 1 | At least one blocked digest matched |
| 2 | Guard could not run (missing or invalid hash list, unreadable target) |

## Verification

```bash
python3 scripts/entity_leak_guard.py
python3 -m pytest scripts/test_entity_leak_guard.py -q
```

## Adding a blocked name

Compute the digest locally and append it to the `hashes` array. Never commit
the plaintext name:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' '<name>'
```
