# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: the registry stores only SHA-256 digests of
blocked names, so the guard itself can never become the leak.

## Location

The single implementation lives at `scripts/entity_leak_guard.py`. It covers
every surface (source code, prompts, logs, context bundles) through one
recursive walk with a shared extension filter - there is no per-surface copy.

## Usage

```bash
# Recommended: salt supplied via the environment, never committed.
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 scripts/entity_leak_guard.py --root .

# Unsalted mode (usable where no secret can be injected).
python3 scripts/entity_leak_guard.py --root .

# Machine-readable report.
python3 scripts/entity_leak_guard.py --root . --json

# Falsification self-test: proves the gate actually blocks.
python3 scripts/entity_leak_guard.py --self-test
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; report states how many files and hashes were compared. |
| 1 | At least one blocked digest matched; report lists `path:line hash_prefix=...` only. |
| 2 | Configuration or registry error (missing registry, plaintext entry, malformed JSON). |

## Report contents

The report contains only:

* the file path,
* the line number,
* a 12-character prefix of the matched SHA-256 digest,
* aggregate counts (`files_scanned`, `hashes_compared`, `registry_size`).

No plaintext blocked name is ever stored, printed or logged by the guard.

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest to
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`:

```bash
python3 - <<'PY'
import hashlib, os
salt = os.environ.get("ENTITY_LEAK_GUARD_SALT", "")
name = input("blocked name: ")
payload = (salt + "\x00" + name) if salt else name
print(hashlib.sha256(payload.encode("utf-8")).hexdigest())
PY
```

The registry loader rejects any entry that is not a 64-character lowercase
hex digest, so a plaintext name cannot be smuggled into the registry.

## Salt handling

The salt is a secret supplied via the `ENTITY_LEAK_GUARD_SALT` environment
variable (or `--salt`). It is never committed and never printed. When a salt
is active, candidates are hashed as `sha256(salt + "\x00" + token)`, which
prevents precomputed rainbow tables from recovering short names.

## CI gate

The guard runs in `.github/workflows/ci.yml` as a blocking step. A non-zero
exit fails the build.

## Verification

```bash
python3 scripts/entity_leak_guard.py --self-test
python3 scripts/entity_leak_guard.py --root .
```
