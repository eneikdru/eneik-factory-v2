# Entity Leak Guard

Blind SHA-256 leak guard for the Factory 2.0 entity registry.

## What it does

`scripts/entity_leak_guard.py` compares SHA-256 hashes of blocked names against
every scanned artefact. A leak is detected without the guard ever holding or
printing a real blocked name.

## Surfaces covered

A single implementation scans code, prompts, logs and context bundles. The
default targets are `src`, `scripts`, `docs`, `frontend/src`, `logs`, `context`
and `contexts`; additional paths can be passed with `--target`.

## Blocked hash registry

`docs/factory-2.0/blocked_hashes.json` stores digests only:

```json
{
  "algorithm": "sha256",
  "blocked_hashes": ["<64-char lowercase hex sha256>"]
}
```

Plaintext blocked names must never be committed to this file or any other
repository path.

## Output contract

The guard prints only file path, line number and a 12-character hash prefix:

```
entity_leak_guard: files_scanned=42 hashes_compared=1337 matches=1
LEAK src/example.txt:7 sha256:3f9a1c0b7d2e
```

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states files and hashes compared |
| 1 | At least one blocked hash matched |
| 2 | Configuration or usage error |

## Verification

```
python3 scripts/entity_leak_guard.py
```

A clean tree exits `0`. An injected blocked token exits `1` and reports only
the file path, line number and hash prefix of the match.
