# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in scanned artefacts without ever holding or printing a plaintext name.

## Contract

- The blocked set is loaded from `docs/factory-2.0/blocked_hashes.json` as
  SHA-256 hex digests only. An entry that is not a 64-character hex digest is
  a configuration error and the guard fails closed (exit code `2`).
- Every scanned line is tokenised and each token is hashed. A token whose
  digest is in the blocked set is a match.
- A match is reported as `path:line: blocked-hash <prefix>`, where `<prefix>`
  is the first 12 hex characters of the digest. The plaintext token is never
  printed, logged or written to any artefact.
- The guard's own source, stdout and log output therefore contain hashes and
  file references only.

## Exit codes

| Code | Meaning |
|------|---------|
| `0`  | Clean tree. The report states how many files and hashes were compared. |
| `1`  | At least one blocked hash matched. This is the blocking gate failure. |
| `2`  | Configuration or usage error. The guard fails closed. |

## Surfaces

A single implementation walks every configured surface. By default these are
`src`, `scripts`, `docs`, `frontend/src`, `logs` and `context-bundles`, so code,
prompts, logs and context bundles are all covered by the same scanner rather
than a copy per surface. Additional surfaces can be added with a repeatable
`--surface` flag.

## Usage

```sh
python3 scripts/entity_leak_guard.py
```

With an explicit root and blocked hash file:

```sh
python3 scripts/entity_leak_guard.py \
  --root . \
  --blocked-hashes docs/factory-2.0/blocked_hashes.json
```

## Verification

Clean tree:

```sh
python3 scripts/entity_leak_guard.py; echo "exit=$?"
```

Expected: `entity_leak_guard: clean - <N> files scanned, <M> hashes compared`
and `exit=0`.

Injected blocked token (the token is hashed into a temporary blocked hash file
so the plaintext never appears in the command's own report):

```sh
python3 - <<'PY'
import hashlib, json, pathlib, subprocess, sys, tempfile
name = "injected-blocked-token"
digest = hashlib.sha256(name.encode()).hexdigest()
with tempfile.TemporaryDirectory() as tmp:
    root = pathlib.Path(tmp)
    (root / "sample.txt").write_text(f"prefix {name} suffix\n", encoding="utf-8")
    blocked = root / "blocked.json"
    blocked.write_text(json.dumps([digest]), encoding="utf-8")
    result = subprocess.run(
        [sys.executable, "scripts/entity_leak_guard.py",
         "--root", str(root), "--blocked-hashes", str(blocked),
         "--surface", "sample.txt"],
        capture_output=True, text=True,
    )
    print(result.stdout.strip())
    print(result.stderr.strip())
    print(f"exit={result.returncode}")
    assert result.returncode == 1, result.returncode
    assert digest[:12] in (result.stdout + result.stderr)
    assert name not in (result.stdout + result.stderr)
PY
```

Expected: a `sample.txt:1: blocked-hash <prefix>` line, `exit=1`, and the
plaintext token absent from the output.
