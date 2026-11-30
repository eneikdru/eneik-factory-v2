# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner that detects blocked
names in any scanned artefact without the guard itself ever holding or
printing a plaintext blocked name.

## How it works

- `docs/factory-2.0/blocked_hashes.json` holds only pre-computed SHA-256
  hashes of blocked names. Plaintext names are never stored here.
- `scripts/entity_leak_guard.py` walks every configured surface (source,
  prompts, logs, context bundles) with a single implementation, hashes
  each token, and compares it against the blocked set.
- On a match the guard reports only the file path, line number and a
  short hash prefix. It never echoes the matched token.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states files scanned and hashes compared |
| 1 | At least one blocked hash found (blocking) |
| 2 | Configuration or usage error |

## Usage

```sh
python3 scripts/entity_leak_guard.py
python3 scripts/entity_leak_guard.py --root src --root docs
```

## CI gate

The guard runs as a blocking step in `.github/workflows/ci.yml`. A
non-zero exit fails the build.
