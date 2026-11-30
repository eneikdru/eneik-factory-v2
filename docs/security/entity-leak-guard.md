# Entity Leak Guard (blind SHA-256)

The entity leak guard (`scripts/entity_leak_guard.py`) scans repository
artifacts for blocked entity names without ever storing those names in
plaintext. It is the enforcement mechanism behind the anonymisation promise of
Factory 2.0: entities are referenced only by opaque codes (`ENT-001`..`ENT-086`)
and the guard itself cannot become the leak.

## Design

- **Digest-only blocklist.** `docs/factory-2.0/blocked_hashes.json` maps a
  salted SHA-256 digest to an opaque label. The guard rejects any blocklist key
  that is not a 64-character lowercase hex digest, so a plaintext name cannot be
  smuggled in.
- **Blind comparison.** The scanner tokenises each scanned line and hashes each
  candidate token with the same salt. Only digests are compared; the guard never
  materialises a blocked name.
- **Fail loud.** A missing scan target, unreadable file, or malformed blocklist
  is a configuration error (exit code `2`), never a silent pass.

## Usage

```bash
python3 scripts/entity_leak_guard.py .
python3 scripts/entity_leak_guard.py src/main --blocklist docs/factory-2.0/blocked_hashes.json
```

Exit codes:

| Code | Meaning |
|------|---------|
| `0`  | Scan completed, no blocked entity found. Prints a scanned-artifact summary. |
| `1`  | At least one blocked entity found. Reports `path:line` and the opaque label. |
| `2`  | Configuration error (missing target, bad blocklist, unreadable file). |

## Salt

The salt is not a secret; it only prevents trivial rainbow-table reversal of the
digest blocklist. It is resolved from `--salt`, then `ENTITY_LEAK_GUARD_SALT`,
and finally a built-in deterministic default so that digests are stable across
runs and CI.

## Adding a blocked entity

Compute the digest with the same salt and add it to the `blocked` map with an
opaque label:

```bash
python3 - <<'PY'
import hashlib
salt = "eneik-entity-leak-guard-v1"
name = "<blocked-name>"
print(hashlib.sha256((salt + name).encode()).hexdigest())
PY
```

Never commit the plaintext name.
