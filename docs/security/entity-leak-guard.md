# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked names in
any scanned artefact without the guard itself ever holding or printing a real
name.

## How it works

1. `docs/factory-2.0/blocked_hashes.json` holds **only** lowercase SHA-256 hex
digests of blocked tokens. Plaintext names are rejected at load time.
2. `scripts/entity_leak_guard.py` walks the requested paths (default: the
repository root, minus VCS/venv/build directories), reads each text file, and
hashes every token on every line.
3. A match is reported as `path:line sha256:<12-char prefix>` — never the
matched text.

One implementation covers every surface. Code, prompts, logs and context
bundles are all just text files fed to the same `scan_text` function; there is
no per-surface copy.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean: no blocked digest found |
| 1 | Leak found |
| 2 | Configuration error (missing/malformed hash file) |

## Usage

```bash
python3 scripts/entity_leak_guard.py                 # scan the repo
python3 scripts/entity_leak_guard.py src docs        # scan specific paths
python3 scripts/entity_leak_guard.py --json          # machine-readable report
```

## Verification

```bash
# Clean tree: exits 0 and reports counts
python3 scripts/entity_leak_guard.py; echo "exit=$?"

# Injected blocked token: exits 1 and prints only path, line and hash prefix
printf 'harmless\nBLOCKED_TOKEN_PLACEHOLDER\n' > /tmp/leak_probe.txt
python3 scripts/entity_leak_guard.py /tmp/leak_probe.txt; echo "exit=$?"
```

The guard's own source, stdout and log output contain hashes and file
references only. No plaintext blocked name appears anywhere in the guard.
