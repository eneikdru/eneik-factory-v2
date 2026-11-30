# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It compares the SHA-256
digest of every token in the scanned artefacts against a list of blocked
digests, and reports only the file path, line number and hash prefix of any
match. The guard never holds, prints or logs a plaintext blocked name.

## Why blind

A guard that prints the name it found becomes a second leak: the report, the
CI log and the developer's terminal all become copies of the secret. Hashing
the blocked names up front and hashing each scanned token means the guard's
own source, stdout and log output contain hashes and file references only.

## Surfaces

One implementation covers every surface. Surfaces are configuration, not code
paths:

| Surface | Default path |
| --- | --- |
| code | `src/` |
| scripts | `scripts/` |
| prompts | `prompts/` |
| logs | `logs/` |
| context | `context/` |
| context-bundles | `context_bundles/` |
| docs | `docs/` |

Adding a surface is a `--surface NAME=PATH` argument or an entry in
`DEFAULT_SURFACES`; it is never a new scanner.

## Blocked hash file

`docs/factory-2.0/blocked_hashes.json` is a JSON array of 64-character
SHA-256 hex digests, or an object with a top-level `hashes` array. Any entry
that is not a hex digest is rejected and the guard fails closed (exit 2)
rather than silently skipping it.

## Exit codes

| Code | Meaning |
| --- | --- |
| 0 | clean tree, no blocked hash found |
| 1 | at least one blocked hash found |
| 2 | configuration or IO error (fail closed) |

## Verification

```
python -m unittest scripts.test_entity_leak_guard -v
python scripts/entity_leak_guard.py --root .
```

The first command proves detection of an injected blocked hash token and
clean-tree behaviour. The second is the gate command wired into CI.
