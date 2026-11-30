# Blind SHA-256 Leak Guard

`tools/entity_leak_guard.py` is the single implementation that scans every
surface (source code, prompts, logs, context bundles) for blocked entity
names. It never holds or prints a plaintext blocked name.

## How it works

1. `tools/entity_leak_blocklist.json` lists blocked names.
2. The guard hashes each name with SHA-256 at load time and discards the
   plaintext immediately.
3. Every whitespace-delimited token in every scanned file is hashed and
   compared against the blocked digest set.
4. On a match the guard prints only the file path, line number and the first
   12 hex characters of the digest, then exits non-zero.

## Usage

```bash
python3 tools/entity_leak_guard.py            # scan the repository
python3 tools/entity_leak_guard.py path/to/f  # scan a specific file
```

Exit codes: `0` clean, `1` leak detected, `2` configuration error.

## Adding a blocked name

Never write the name into a file. Pipe it through the hashing helper:

```bash
printf '%s\n' 'the-name' | python3 tools/hash_entity_name.py
```

Then add the resulting digest to the blocklist's `blocked_hashes` array.

## Verification

```bash
python3 -m unittest tools/test_entity_leak_guard.py -v
```
