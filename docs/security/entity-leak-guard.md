# Entity Leak Guard (blind SHA-256)

## Purpose

`tools/entity_leak_guard.py` is a CI-usable scanner that detects blocked entity
names in repository artifacts **without storing those names in plaintext**.
The guard holds only salted SHA-256 digests, so the guard itself cannot become
the leak.

## Design

- **Digest-only blocklist.** `tools/entity_leak_blocklist.json` contains a list
  of salted SHA-256 hex digests. No plaintext entity names are stored.
- **Salted hashing.** Each candidate token is normalized (lowercased) and hashed
  as `sha256(salt + "\x00" + token)`. The salt is supplied at runtime via
  `--salt` or the `ENTITY_LEAK_GUARD_SALT` environment variable; it is never
  committed.
- **Fail loud.** A missing scan target, missing salt, or malformed blocklist
  exits with status `2` and a diagnostic on stderr. The guard never silently
  passes.
- **Hit reporting.** A blocked token produces `LEAK <path>:<line>` on stderr and
  exit status `1`.
- **Clean summary.** A clean scan prints `scanned=<n> skipped=<n>
  blocklist_digests=<n> hits=0` and exits `0`.

## Usage

```bash
export ENTITY_LEAK_GUARD_SALT="<runtime secret from Vault>"
python3 tools/entity_leak_guard.py src docs \
  --blocklist tools/entity_leak_blocklist.json
```

## Verification

```bash
python3 -m pytest tools/test_entity_leak_guard.py -q
```

## Threat model notes

- The salt is a secret; without it the digests are not reversible by an
  attacker who obtains the blocklist file.
- The guard scans text artifacts only; binary extensions are skipped.
- The guard is intentionally dependency-free (stdlib only) so it can run in any
  CI image without supply-chain surface.
