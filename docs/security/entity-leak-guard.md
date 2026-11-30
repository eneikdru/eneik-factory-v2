# Entity Leak Guard

The leak guard (`scripts/entity_leak_guard.py`) is a blind SHA-256 scanner. It
compares the SHA-256 hash of every token in every scanned artefact against a
set of blocked hashes and exits non-zero on the first match.

## Blindness invariant

The guard never holds or prints a plaintext blocked name. Its configuration
(`docs/factory-2.0/blocked_hashes.json`) contains only 64-character hex
digests. Its stdout, stderr and log output contain only:

- the file path of the match,
- the line number of the match,
- the first 12 hex characters of the matching digest.

## Surfaces

A single implementation covers all surfaces. By default the guard scans
`src`, `scripts`, `docs`, `frontend/src`, `logs` and `context-bundles`.
Additional surfaces can be added with repeated `--surface` flags; there is no
per-surface copy of the scanner.

## Usage

```
python3 scripts/entity_leak_guard.py
python3 scripts/entity_leak_guard.py --surface path/to/extra --surface other
```

Exit codes: `0` clean, `1` blocked hash found, `2` configuration error.

## Verification

```
python3 scripts/entity_leak_guard.py
```

A clean tree prints the number of files scanned and the number of hashes
compared. An injected blocked token produces a `LEAK <path>:<line>
sha256:<prefix>` line and exit code `1`.
