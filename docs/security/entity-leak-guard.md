# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner that detects blocked entity
names in any scanned artefact without ever holding or printing a plaintext
name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` stores only SHA-256 digests of
   blocked names.
2. `scripts/entity_leak_guard.py` walks the configured targets (code, prompts,
   logs, context bundles) with a single implementation.
3. For every candidate token in a file, the guard computes its SHA-256 digest
   and compares it against the blocklist.
4. On a match the guard prints `LEAK <path>:<line> sha256:<prefix>` and exits
   non-zero. On a clean tree it prints a summary and exits zero.

## Usage

```bash
python3 scripts/entity_leak_guard.py
python3 scripts/entity_leak_guard.py --blocklist docs/factory-2.0/blocked_hashes.json src scripts docs
```

Exit codes: `0` clean, `1` leak detected, `2` configuration error.

## Guarantees

- The guard's source, stdout and log output contain hashes and file references
  only, never a plaintext blocked name.
- A single implementation covers code, prompts, logs and context bundles.
- The guard is wired into CI as a hard blocking gate.
