# Entity Leak Guard

The entity leak guard is a **blind** SHA-256 scanner. It detects blocked
entity names in scanned artefacts without ever holding or printing a
plaintext blocked name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` holds only SHA-256 hex digests of
   blocked names. The guard never reads plaintext names.
2. `scripts/entity_leak_guard.py` walks the requested roots, tokenises each
   line, hashes every token with SHA-256 and compares the digest against the
   blocked set.
3. A match is reported as `path:line:hash_prefix` - never the matched token.

One implementation covers every surface: source code, prompts, logs and
context bundles. There is no per-surface copy.

## Usage

```bash
python3 scripts/entity_leak_guard.py .
python3 scripts/entity_leak_guard.py src scripts docs --hashes docs/factory-2.0/blocked_hashes.json
```

## Exit codes

| Code | Meaning |
|------|---------|
| `0`  | Clean tree. Report states how many files and hashes were compared. |
| `1`  | At least one blocked hash matched. Hard blocking gate. |
| `2`  | Configuration or usage error (missing/invalid hash file, bad flag). |

## Output contract

- On a match, stdout contains only `path:line:hash_prefix` lines.
- The summary line states the number of matches, files compared and hashes
  compared.
- Neither stdout, stderr, logs nor the guard's own source contain a plaintext
  blocked name.

## Verification

```bash
# Clean tree: exits 0 and reports counts
python3 scripts/entity_leak_guard.py .

# Injected blocked token: exits 1 and reports path:line:hash_prefix only
printf 'leaked-token\n' > /tmp/leak_probe.txt
python3 - <<'PY'
import hashlib, json, pathlib
p = pathlib.Path('docs/factory-2.0/blocked_hashes.json')
data = json.loads(p.read_text())
digest = hashlib.sha256(b'leaked-token').hexdigest()
if isinstance(data, list):
    data.append(digest)
elif isinstance(data, dict):
    data.setdefault('hashes', []).append(digest)
p.write_text(json.dumps(data, indent=2))
PY
python3 scripts/entity_leak_guard.py /tmp/leak_probe.txt; echo "exit=$?"
```
