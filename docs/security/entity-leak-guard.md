# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in scanned artefacts without ever holding or printing a plaintext name.

## How it works

1. Blocked names are loaded from `docs/factory-2.0/blocked_hashes.json`.
2. Each name is hashed with SHA-256 and the plaintext is discarded immediately.
3. Every scanned file is tokenised and each candidate token is hashed.
4. A match is reported as `LEAK <path>:<line> sha256:<hash-prefix>`.

Only file paths, line numbers and hash prefixes ever appear in stdout, logs or
source. The guard's own source contains no plaintext blocked name.

## Surfaces covered

A single implementation covers every surface. The default roots are:

- `src`
- `scripts`
- `docs`
- `frontend/src`
- `src/main/resources`

Additional roots can be passed with `--root` (repeatable).

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree, no blocked hash matched |
| 1 | At least one blocked hash matched |
| 2 | Configuration or input error |

## Verification

```bash
python3 scripts/entity_leak_guard.py
```

On a clean tree the guard prints `scanned <N> files, compared <M> hashes` and
exits zero. With an injected blocked token it prints a `LEAK` line and exits
non-zero.
