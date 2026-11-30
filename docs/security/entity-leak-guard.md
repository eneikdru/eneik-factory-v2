# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in repository artefacts without ever holding or printing a plaintext
blocked name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` contains only SHA-256 digests of
   blocked names. No plaintext name is stored in the repository.
2. `scripts/entity_leak_guard.py` walks every configured surface, tokenises
   each line, hashes each candidate token with SHA-256, and compares the
   digest against the blocked registry.
3. On a match the guard prints only the file path, the line number and a
   12-character hash prefix, then exits non-zero.

## Surfaces covered

A single implementation covers all surfaces; there is no per-surface copy:

- source code (`src/**`)
- prompts (`prompts/**`)
- logs (`logs/**`)
- context bundles (`context/**`)
- documentation and configuration (`docs/**`, `scripts/**`)

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean tree; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched; the gate is blocking.
- `2` - configuration or usage error.

## Verification

```bash
python3 scripts/entity_leak_guard.py --root .
```

Expected on a clean tree: exit `0` and a report of the form
`entity_leak_guard: OK - N file(s) compared against M hash(es)`.

To prove the guard catches an injected blocked token, add a temporary file
containing a token whose SHA-256 is present in the blocked registry, run the
guard, and confirm it exits `1` and prints only the path, line and hash
prefix. Remove the temporary file afterwards.

## Security properties

- The guard never writes a plaintext blocked name to stdout, stderr or logs.
- The guard's own source contains no plaintext blocked name.
- The blocked registry is digest-only, so the guard itself cannot leak a name.
