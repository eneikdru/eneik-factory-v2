# Entity Leak Guard

The entity leak guard is a blind, hash-only scanner. It detects whether a
blocked entity name has leaked into any scanned artefact without the guard
ever holding, printing or logging a plaintext blocked name.

## How it works

1. The blocked-name catalogue (`docs/factory-2.0/blocked_hashes.json`) stores
   only SHA-256 digests, never plaintext names.
2. The guard walks the tree once and extracts candidate tokens from every
   scannable file (source code, prompts, logs, context bundles).
3. Each candidate token is hashed with SHA-256 and compared against the
   blocked digest set.
4. On a match the guard reports only the file path, the line number and a
   12-character hash prefix. The plaintext name is never reconstructed.

A single scanner implementation covers all surfaces; there is no per-surface
copy of the matching logic.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean tree; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched.
- `2` - configuration or usage error (e.g. unreadable catalogue).

## Report format

Clean tree:

```
OK: no blocked hash matched; 412 file(s) scanned, 91834 hash(es) compared
```

Leak detected:

```
LEAK src/main/java/com/example/Foo.java:42 sha256:9f2c1a0b7d3e
FAIL: 1 blocked hash match(es) across 412 file(s); 91834 hash(es) compared
```

## Guarantees

- The guard's source, stdout and log output contain hashes and file
  references only, never a plaintext blocked name.
- The catalogue is validated to contain 64-character hex digests only; a
  plaintext entry is rejected as a configuration error.
- The guard is wired into `scripts/audit_pr.py` and the local verification
  runner as a hard blocking gate.
