# Entity Leak Guard (Blind SHA-256 Scanner)

## Purpose

Detect blocked entity names in any scanned artefact without the guard ever
holding or printing a plaintext blocked name.

## Design

- Blocked names live in `docs/factory-2.0/blocked_hashes.json` as lowercase
  hex SHA-256 digests of the normalized (trimmed, lowercased) name. The file
  contains no plaintext names.
- `scripts/entity_leak_guard.py` tokenizes every text artefact in the scanned
  surfaces, hashes each token, and compares the digest against the registry.
- One implementation covers all surfaces: code, prompts, logs and context
  bundles. There is no per-surface copy.
- Output is restricted to `path:line sha256:<prefix>`. The guard's own source,
  stdout and logs therefore contain hashes and file references only.

## Usage

```
python3 scripts/entity_leak_guard.py
python3 scripts/entity_leak_guard.py --surface src --surface logs
```

Exit codes: `0` clean, `1` match found, `2` configuration error.

## Verification

```
python3 scripts/entity_leak_guard.py
# entity_leak_guard: OK - <N> file(s) scanned, <M> hash(es) compared, 0 matches
```

Falsification: inject a token whose SHA-256 is in the registry into a scanned
file; the guard exits `1` and prints only the path, line and hash prefix.
