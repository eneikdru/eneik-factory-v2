# Entity Leak Guard (Blind SHA-256 Scanner)

## Purpose

Detect blocked entity names in any scanned artefact **without the guard ever
holding or printing a plaintext name**. Detection is hash-only.

## How it works

1. Blocked names are stored as lowercase hex SHA-256 digests in
   `docs/factory-2.0/blocked_hashes.json`. The registry never contains a
   plaintext name.
2. `scripts/entity_leak_guard.py` walks the requested roots, tokenizes each
   line of each artefact, hashes every token with SHA-256, and compares the
   digest against the registry.
3. A match is reported as `path:line:hash-prefix` only. The guard's stdout,
   stderr and logs therefore contain hashes and file references only.

## Covered surfaces

A single implementation covers all surfaces: source code, prompts, logs and
context bundles. There is no per-surface copy. Extensions are listed in
`SCAN_EXTENSIONS`; noise directories (`.git`, `.eneik`, `node_modules`,
`target`, `build`, `dist`, virtualenvs) are skipped.

## Usage

```bash
python3 scripts/entity_leak_guard.py .
python3 scripts/entity_leak_guard.py --registry docs/factory-2.0/blocked_hashes.json src scripts docs
```

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states files and hashes compared |
| 1 | At least one blocked hash matched |
| 2 | Configuration or usage error |

## Adding a blocked name

Never write the plaintext name into the repository. Compute the digest
out-of-band and append it to `hashes` in the registry:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "<name>"
```

## Verification

```bash
python3 -m pytest scripts/tests/test_entity_leak_guard.py -q
```
