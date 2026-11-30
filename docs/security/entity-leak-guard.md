# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It never holds or prints a
plaintext blocked name: the blocked set is a list of SHA-256 digests, and the
scanner hashes candidate tokens from each artefact before comparing.

## Surfaces covered

A single implementation (`scripts/entity_leak_guard.py`) scans code, prompts,
logs and context bundles. There is no per-surface copy.

## Gate contract

| Exit | Meaning |
| ---- | ------- |
| 0 | Clean tree. Report states files scanned and hashes compared. |
| 1 | At least one blocked hash matched. Report lists path, line and hash prefix. |
| 2 | Configuration or usage error. |

## Verification

```
python3 scripts/entity_leak_guard.py .
```

On a clean tree the command exits 0 and prints
`entity_leak_guard: clean files=<n> hashes_compared=<m>`.

To prove detection, inject a token whose SHA-256 is in the blocked set into a
temporary file and re-run; the guard exits 1 and prints
`LEAK <path>:<line> hash=<prefix>` with no plaintext name.
