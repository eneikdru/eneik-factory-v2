# Entity Leak Guard

Blind SHA-256 scanner that detects blocked entity names in repository artifacts
without ever storing those names in plaintext. The blocklist holds only salted
SHA-256 digests; the scanner hashes candidate tokens from scanned files and
compares digests.

## Usage

```bash
python3 tools/security/entity_leak_guard.py [--blocklist PATH] [--salt SALT] [TARGET ...]
```

- Exit `0`: scan completed, no blocked tokens found; prints a scanned-artifact summary.
- Exit `1`: at least one blocked token found; prints `LEAK <path>:<line> digest=<hex>`.
- Exit `2`: scan target or blocklist missing/malformed (fail loudly, never silently pass).

## Blocklist format

```json
{
  "salt": "eneik-entity-leak-guard-v1",
  "digests": ["<64-hex-sha256>"]
}
```

To add a blocked name, compute its digest with the configured salt and append
the hex digest. Never commit the plaintext name.

## Verification

```bash
python3 -m unittest discover -s tools/security -p 'test_*.py' -v
```
