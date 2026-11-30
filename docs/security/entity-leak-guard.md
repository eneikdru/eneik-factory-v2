# Blind SHA-256 Entity Leak Guard

## Purpose

`scripts/entity_leak_guard.py` is a hard blocking gate that detects blocked
entity names leaking into any scanned artefact without the guard itself ever
holding or printing a plaintext blocked name.

## How it works

1. The registry `docs/factory-2.0/blocked_hashes.json` stores only lowercase
   hex SHA-256 digests of blocked names (normalised as `strip().lower()`).
2. The guard tokenises every scanned file and hashes each token.
3. A token whose digest is present in the registry is reported as
   `path:line sha256:<12-char-prefix>`.
4. The guard exits non-zero on any match, zero on a clean tree.

## Covered surfaces

A single implementation covers all surfaces: source code (`src/`),
scripts (`scripts/`), documentation (`docs/`), frontend (`frontend/`),
prompts (`prompts/`), logs (`logs/`) and context bundles (`context/`,
`contexts/`, `bundles/`). Missing directories are skipped silently.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched (blocking gate failure).
- `2` - configuration error (missing or malformed registry).

## Security properties

- The guard never prints, logs, or returns a plaintext blocked name.
- If the registry contains a `names` field, those names are hashed in memory
  and immediately discarded; only digests are retained.
- Reports contain file paths, line numbers and hash prefixes only.

## Adding a blocked name

Compute the digest locally and append it to the `hashes` array:

```bash
python3 -c "import hashlib,sys; print(hashlib.sha256(sys.argv[1].strip().lower().encode()).hexdigest())" '<name>'
```

Never commit the plaintext name.
