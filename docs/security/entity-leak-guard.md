# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in scanned artefacts without ever holding or printing a plaintext name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` holds only 64-character SHA-256
digests of blocked names.
2. `scripts/entity_leak_guard.py` walks every declared surface (code, prompts,
   logs, context bundles) with one implementation, hashes each candidate token
   and trimmed line, and compares the digest against the blocked set.
3. A match is reported as `path:line: sha256:<12-char prefix>`. The plaintext
   token is never printed, logged or stored.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states files and hashes compared |
| 1 | At least one blocked hash found (blocking) |
| 2 | Guard misconfiguration (missing or invalid hash file) |

## Verification

```
python3 scripts/entity_leak_guard.py
```

Expected on a clean tree: exit 0 and a line of the form
`entity_leak_guard: compared N hashes against M files across K surfaces; 0 match(es)`.

## Adding a blocked name

Compute the digest locally and add only the digest to
`docs/factory-2.0/blocked_hashes.json`:

```
printf '%s' 'the-blocked-name' | sha256sum
```

Never commit the plaintext name.
