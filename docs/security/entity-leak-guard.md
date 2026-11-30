# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: the registry stores only SHA-256 digests of
blocked names, so the guard itself cannot become the leak.

## Usage

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; report states how many hashes were compared across how many files. |
| 1 | At least one blocked digest matched; report lists `LEAK <path>:<line> hash_prefix=<12 hex>`. |
| 2 | Configuration error (missing/unreadable registry, or a registry entry that is not a 64-character hex digest). |

## Adding a blocked name

Never commit the plaintext. Hash it locally with the shared salt and append
the digest to `docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`:

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" python3 - <<'PY'
import hashlib, os
name = input("blocked name: ")
salt = os.environ["ENTITY_LEAK_GUARD_SALT"]
print(hashlib.sha256((salt + name).encode("utf-8")).hexdigest())
PY
```

## Salt handling

The salt is a secret supplied via the `ENTITY_LEAK_GUARD_SALT` environment
variable (override the variable name with `--salt-env`). It is never
committed and never printed. Without a salt the guard still runs, but warns
on stderr: an unsalted SHA-256 of a short name is reversible via rainbow
tables.

## Covered surfaces

One implementation covers code, prompts, logs and context bundles: a single
recursive walk with a shared extension/basename filter (`SCANNED_EXTENSIONS`,
`SCANNED_BASENAMES`). Binary files, dependency caches, build output and the
orchestrator's own bookkeeping directory are skipped.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```
