# Entity Leak Guard

The blind SHA-256 leak guard (`tools/entity_leak_guard.py`) scans repository
artifacts for plaintext occurrences of blocked entity names while storing only
salted SHA-256 digests of those names. The guard itself cannot become the leak.

## Usage

```sh
ENTITY_LEAK_GUARD_SALT=<salt> python3 tools/entity_leak_guard.py <targets...>
```

- Exit `0`: clean scan, prints `scanned N artifact(s)`.
- Exit `1`: leak detected, prints `LEAK <file>:<line> digest=<prefix>`.
- Exit `2`: configuration or target error (missing salt, missing blocklist,
  missing scan target) - fails loudly, never silently passes.

## Blocklist

`tools/entity_leak_blocklist.json` contains only salted SHA-256 digests. To add
a blocked name, compute `sha256(salt + name)` and append the hex digest. Never
commit the plaintext name.

## Verification

```sh
python3 -m unittest tools/test_entity_leak_guard.py -v
```
