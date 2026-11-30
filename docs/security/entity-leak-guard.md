# Entity Leak Guard (Blind SHA-256 Scanner)

## Purpose

`scripts/entity_leak_guard.py` is a hard blocking gate that detects blocked
entity names in scanned artefacts **without ever holding or printing a
plaintext name**. It compares SHA-256 hashes of candidate tokens against a
registry of blocked hashes.

## Blindness invariant

The guard's own source, stdout and log output contain hashes and file
references only. The blocked-hash registry (`docs/factory-2.0/blocked_hashes.json`)
stores 64-character hex digests, never plaintext names. A match is reported as:

```
<path>:<line>:<hash_prefix>
```

where `hash_prefix` is the first 12 hex characters of the SHA-256 digest.

## Covered surfaces

A single implementation covers code, prompts, logs and context bundles. The
default surface set is `src`, `scripts`, `docs`, `frontend`, `logs`, `context`,
`contexts`, `prompts`. Additional surfaces can be added with `--surface`.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean tree; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched.
- `2` - configuration or usage error.

## Verification

```bash
python3 scripts/entity_leak_guard.py --root .
```

Expected on a clean tree: exit `0` and a final line of the form
`entity_leak_guard: files_scanned=<N> hashes_compared=<M> matches=0`.

## Falsification test

An injected blocked token must cause a non-zero exit and a report containing
only the file path, line number and hash prefix. The test computes the SHA-256
of a synthetic token, writes it into a temporary blocked-hash registry, injects
the token into a temporary file, and asserts the guard exits `1` while the
plaintext token never appears in the guard's output.
