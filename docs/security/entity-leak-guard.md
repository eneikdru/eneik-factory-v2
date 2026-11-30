# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked names in
scanned artefacts without ever holding or printing a real name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` stores only SHA-256 hex digests of
   blocked names. Plaintext names are never committed.
2. `scripts/entity_leak_guard.py` tokenises each line of every scanned file and
   hashes each candidate token (and short multi-token windows) with SHA-256.
3. A match is reported as `LEAK <path>:<line> hash=<prefix>` - file path, line
   number and hash prefix only. The plaintext name is never reconstructed.

## Surfaces

A single implementation covers all surfaces: `src`, `scripts`, `docs`,
`frontend/src`, `logs` and `context-bundles`. There is no per-surface copy.

## Exit codes

- `0` - clean tree; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched (blocking).
- `2` - configuration error (missing or malformed hash registry).

## Verification

```
python3 scripts/entity_leak_guard.py
```

To prove the guard catches an injected blocked token, add the SHA-256 of a test
string to the registry, place that string in a scanned file, and confirm the
guard exits non-zero and prints only the path, line and hash prefix.
