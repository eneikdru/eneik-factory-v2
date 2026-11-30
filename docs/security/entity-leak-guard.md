# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked names
without ever holding or printing a plaintext blocked name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` holds only SHA-256 hex digests of
   blocked names. No plaintext name is stored in the repository.
2. `scripts/entity_leak_guard.py` tokenises every scanned artefact, hashes each
   token with SHA-256, and compares the digest against the blocked set.
3. A single implementation covers all surfaces: code, prompts, logs and
   context bundles. There is no per-surface copy.

## Output contract

On a match the guard prints only:

```
LEAK <path>:<line> sha256:<12-char-prefix>
```

It never prints the matched token, the blocked name, or the full digest.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states how many files and hashes were compared |
| 1 | At least one blocked hash found (blocking) |
| 2 | Configuration or usage error |

## Verification

```bash
python3 scripts/entity_leak_guard.py
```

A clean tree exits `0` and prints a summary such as
`entity_leak_guard: compared N hashes against M files; 0 match(es)`.

To prove the guard catches an injected blocked token, add the SHA-256 of a
throwaway token to `blocked_hashes.json`, place that token in a scanned file,
and re-run: the guard exits `1` and reports only the file path, line number and
hash prefix.
