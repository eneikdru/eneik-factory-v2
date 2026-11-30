# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner that detects blocked entity
names in scanned artefacts without ever holding or printing a plaintext name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` stores SHA-256 hex digests of blocked
   names. Plaintext names are never stored in the repository.
2. `scripts/entity_leak_guard.py` tokenises every scanned file and hashes each
   token with SHA-256.
3. A token whose digest is in the blocked set is reported as
   `LEAK <path>:<line> sha256:<prefix>` - path, line number and a 12-character
   hash prefix only.

## Surfaces covered

A single recursive walker covers code, prompts, logs and context bundles. There
is no per-surface copy of the matcher.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree, no blocked hash matched |
| 1 | At least one blocked hash matched (blocking) |
| 2 | Configuration or usage error |

## Verification

```bash
python3 scripts/entity_leak_guard.py --root .
```

Expected on a clean tree:

```
entity_leak_guard: compared <N> blocked hashes against <M> files
entity_leak_guard: clean
```

To prove the guard catches an injected blocked token, add the SHA-256 digest of
a test token to a temporary blocked-hash file, write the token into a temporary
file, and run the guard against it. The guard must exit non-zero and print only
the file path, line number and hash prefix.
