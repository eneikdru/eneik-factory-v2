# Entity Leak Guard (Blind SHA-256 Scanner)

## Purpose

`scripts/entity_leak_guard.py` is a hard blocking gate that detects blocked
entity names leaking into any scanned artefact surface. It is **blind**: the
guard never holds, prints, or logs a plaintext blocked name. The only data it
persists and reports is a SHA-256 digest (or a prefix of one).

## How it works

1. The blocked-name registry (`docs/factory-2.0/blocked_hashes.json`) stores
   SHA-256 digests only. The loader rejects any entry that is not a 64-char
   lowercase hex digest, so a plaintext name cannot be smuggled in.
2. The scanner walks every configured surface (source code, prompts, logs,
   context bundles) with a single implementation - there is no per-surface
   copy.
3. For each line it hashes the stripped line and each whitespace-delimited
   token, and compares the digest against the blocked set.
4. On a match it prints `path:line: sha256:<12-char prefix>` and exits `1`.
   On a clean tree it prints the number of files and hashes compared and
   exits `0`.

## Usage

```bash
python3 scripts/entity_leak_guard.py
python3 scripts/entity_leak_guard.py --root src --root prompts
python3 scripts/entity_leak_guard.py --registry docs/factory-2.0/blocked_hashes.json
```

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree, no blocked hash matched |
| 1 | At least one blocked hash matched |
| 2 | Configuration or usage error |

## Adding a blocked name

Hash the name locally and add only the digest:

```bash
printf '%s' 'the-blocked-name' | sha256sum
```

Then append the digest to `blocked_hashes` in the registry. Never commit the
plaintext name.

## Verification

```bash
python3 -m pytest scripts/tests/test_entity_leak_guard.py -q
```
