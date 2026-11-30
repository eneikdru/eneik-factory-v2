# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in any scanned artefact without ever holding or printing a plaintext
blocked name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` holds the SHA-256 hex digests of
   blocked names. Plaintext names are never stored in the repository.
2. `scripts/entity_leak_guard.py` tokenises each scanned file and hashes every
   token with SHA-256.
3. A token whose digest is in the blocked set is reported as
   `LEAK <path>:<line> sha256:<prefix>`.

The guard's own source, stdout and log output contain hashes and file
references only.

## Covered surfaces

A single implementation covers code, prompts, logs and context bundles. The
scanner walks the tree once and applies the same token/hash comparison to every
included file suffix (`.java`, `.py`, `.js`, `.ts`, `.svelte`, `.json`, `.yaml`,
`.md`, `.log`, `.txt`, `.properties`, `.xml`, `.sql`, `.html`, `.css`, `.sh`).

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean tree; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched; the gate blocks the merge.
- `2` - configuration error (missing or malformed hash file).

## Adding a blocked name

Compute the digest locally and add only the digest:

```bash
printf '%s' 'the-blocked-name' | sha256sum
```

Never commit the plaintext name.
