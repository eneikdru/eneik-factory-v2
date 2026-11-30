# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked names in
scanned artefacts without ever holding or printing a plaintext blocked name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` stores only SHA-256 hex digests of
   blocked names. No plaintext name is committed.
2. `scripts/entity_leak_guard.py` tokenises each scanned file and hashes every
   candidate token with SHA-256.
3. A token whose digest is in the registry is reported as a leak.

## Covered surfaces

A single implementation covers code, prompts, logs and context bundles. The
scanner walks the given roots and includes common source, config, prompt,
markdown, log and bundle suffixes. Build and dependency directories
(`node_modules`, `target`, `build`, `dist`, `.venv`, `__pycache__`, `.eneik`)
are excluded.

## Output contract

On a match the guard prints one line per match:

```
LEAK <path>:<line> sha256:<hash-prefix>
```

Only the file path, line number and a 12-character hash prefix are printed.
The plaintext blocked name is never printed, logged or stored.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states how many files and hashes were compared |
| 1 | At least one blocked hash matched |
| 2 | Configuration or usage error |

## Usage

```bash
python3 scripts/entity_leak_guard.py .
python3 scripts/entity_leak_guard.py src docs --registry docs/factory-2.0/blocked_hashes.json
```

## Adding a blocked name

Hash the name locally and append the digest to
`docs/factory-2.0/blocked_hashes.json`. Never commit the plaintext name.

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' '<name>'
```
