# Blind SHA-256 Entity Leak Guard

## Purpose

`scripts/entity_leak_guard.py` detects blocked names in scanned artefacts without
ever holding or printing a plaintext blocked name. Detection is hash-only.

## How it works

1. Blocked names are stored **only** as SHA-256 hex digests in
   `docs/factory-2.0/blocked_hashes.json` (a JSON list, or an object with a
   `hashes` list).
2. The guard walks the scan root, skipping VCS metadata, dependency trees and
   build output, and reads every file whose extension belongs to one of the
   covered surfaces: code, prompts, logs and context bundles.
3. For each candidate token on each line it computes SHA-256 and compares the
   digest against the blocked set.
4. A match is reported as `<path>:<line>:<hash-prefix>` — file path, line number
   and the first 12 hex characters of the digest. The plaintext name is never
   reconstructed, printed or logged.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree. The report states how many files and hashes were compared. |
| 1 | At least one blocked hash found (blocking). |
| 2 | Configuration or usage error (missing/malformed registry, bad root). |

## Usage

```bash
python3 scripts/entity_leak_guard.py --root . --blocked-hashes docs/factory-2.0/blocked_hashes.json
```

## Adding a blocked name

Compute the digest locally and append it to the registry. Never commit the
plaintext name:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' '<name>'
```

## CI gate

`scripts/audit_pr.py` invokes the guard as a hard blocking check; a non-zero
exit fails the audit and blocks merge.
