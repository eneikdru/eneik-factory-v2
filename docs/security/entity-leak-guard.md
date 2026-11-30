# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in any scanned artefact without ever holding or printing a plaintext
blocked name.

## How it works

1. Blocked names are pre-hashed and stored as SHA-256 hex digests in
   `docs/factory-2.0/blocked_hashes.json`. The plaintext names never enter the
   repository.
2. `scripts/entity_leak_guard.py` walks every configured surface (code,
   prompts, logs, context bundles) with a single implementation.
3. For each candidate token on each line, the guard computes its SHA-256 and
   compares it against the blocked hash set.
4. On a match, the guard prints only `path:line: sha256:<prefix>` and exits
   non-zero. On a clean tree it prints the number of files scanned and hashes
   compared, and exits zero.

## Surfaces covered

By default the guard scans `src`, `scripts`, `docs`, `frontend`, `logs`,
`context`, `contexts` and `prompts`. Additional surfaces can be added with
`--surface` without duplicating the implementation.

## Verification

```
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean tree
- `1` - at least one blocked hash matched (hard blocking gate)
- `2` - configuration or usage error

## Output contract

stdout, stderr and logs contain hashes and file references only. A plaintext
blocked name is never emitted by any code path in the guard.
