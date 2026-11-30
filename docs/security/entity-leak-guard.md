# Entity Leak Guard

`scripts/entity_leak_guard.py` is a blind SHA-256 leak guard. It compares
SHA-256 hashes of blocked names against every scanned artefact and never holds
or prints a plaintext blocked name.

## Blocklist

The blocklist lives in `docs/factory-2.0/blocked_hashes.json` and contains only
64-character hex SHA-256 digests. To add a blocked name, hash it locally and add
the digest; never commit the plaintext name.

## Surfaces

A single implementation covers code, prompts, logs and context bundles. The
default surfaces are `src`, `scripts`, `docs`, `frontend`, `prompts`, `logs`,
`context`, `contexts` and `.github`. Missing directories are skipped.

## Output

On a match the guard prints one line per match with the file path, line number
and a 12-character hash prefix, then exits non-zero. On a clean tree it prints
the number of files scanned and hashes compared, then exits zero.

## Verification

```
python3 scripts/entity_leak_guard.py
```

Expected on a clean tree: exit code 0 and a line of the form
`entity_leak_guard: clean; N file(s) scanned, M hash(es) compared`.
