# Blind Entity Leak Guard

## Purpose

`tools/entity_leak_guard.py` scans a tree for blocked entity names while
storing **only salted SHA-256 digests** of those names. The guard itself cannot
become the leak: no plaintext blocked name appears in the scanner source, the
blocklist, or the logs.

## Usage

```bash
python3 tools/entity_leak_guard.py \
  --target src \
  --target docs \
  --blocklist tools/entity_leak_blocklist.txt
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `scanned N artifact(s)` summary. |
| 1 | At least one blocked token found; prints `LEAK path:line digest=...`. |
| 2 | Configuration error or missing scan target (fail loudly). |

## Blocklist format

```
<salt_hex>:<sha256_hex>
```

where `sha256_hex = sha256(bytes.fromhex(salt_hex) + token.encode("utf-8"))`.

To add an entry, compute the digest locally and commit only the digest line:

```bash
python3 -c "import hashlib,sys; s=bytes.fromhex(sys.argv[1]); \
  print(sys.argv[1]+':'+hashlib.sha256(s+sys.argv[2].encode()).hexdigest())" \
  <salt_hex> <token>
```

## Verification

```bash
python3 -m pytest tools/test_entity_leak_guard.py -q
```

Expected: all tests pass. The suite covers injected-token detection with
file/line reporting, clean-run summary, absence of plaintext in the blocklist,
loud failure on a missing target, and malformed-blocklist handling.
