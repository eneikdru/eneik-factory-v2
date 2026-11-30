# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It never holds or prints a
plaintext blocked name: it hashes candidate tokens from every scanned artefact
and compares the digests against a blocked hash set.

## Surfaces covered

A single implementation (`scripts/entity_leak_guard.py`) covers all surfaces:

- code (`.py`, `.java`, `.kt`, `.js`, `.ts`, `.svelte`, ...)
- prompts (`.prompt`, `.md`, `.txt`)
- logs (`.log`)
- context bundles (`.json`, `.yaml`, `.yml`)

There is no per-surface copy of the scanner.

## Reporting contract

On a match the guard prints only:

```
LEAK <path>:<line> sha256:<hash-prefix>
```

It never prints the matched token. On a clean tree it prints the number of
files scanned and the number of hashes compared.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | clean tree |
| 1 | at least one blocked hash found (hard blocking gate) |
| 2 | configuration or usage error |

## Verification

```
python3 scripts/entity_leak_guard.py .
```

Expected on a clean tree: exit 0 and a report stating how many files and
hashes were compared.

To prove the guard catches an injected blocked hash token, hash a throwaway
token, add its digest to a temporary blocked-hash file, write the token into a
temporary file, and scan that file. The guard must exit non-zero and report
only the path, line number and hash prefix.
