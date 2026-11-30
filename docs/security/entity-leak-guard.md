# Entity Leak Guard

`scripts/entity_leak_guard.py` is a blind SHA-256 leak guard. It compares
pre-computed SHA-256 hashes of blocked names against every scanned artefact
and reports only the file path, line number and a short hash prefix of any
match. The guard never holds or prints a plaintext blocked name.

## Surfaces covered

A single implementation scans code, prompts, logs and context bundles. The
default suffix set covers `.java`, `.kt`, `.py`, `.js`, `.ts`, `.svelte`,
`.json`, `.yaml`, `.yml`, `.md`, `.txt`, `.log`, `.properties`, `.xml`,
`.sql` and `.sh`. Use `--include-suffix` to extend the set; do not fork the
scanner per surface.

## Blocked hash source

`docs/factory-2.0/blocked_hashes.json` holds a `hashes` array of 64-char
lowercase hex SHA-256 digests. Plaintext names are rejected at load time.

## Usage

```
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

- `0` - clean tree; the report states how many files and hashes were compared.
- `1` - at least one blocked hash matched; the report lists path, line and
  hash prefix only.
- `2` - configuration or usage error.

## CI gate

The guard runs as a blocking step in `.github/workflows/ci.yml`. A non-zero
exit fails the build.
