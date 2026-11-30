# Entity Leak Guard

`scripts/entity_leak_guard.py` is the blind SHA-256 leak guard for the
weighted entity registry. It detects a blocked entity name in any scanned
artefact **without the guard itself ever holding or printing a real name**.

## Why blind

A leak guard that prints the name it found is a second leak. The guard
therefore reads only pre-computed SHA-256 digests from
`docs/factory-2.0/blocked_hashes.json`, hashes candidate tokens from the
scanned artefacts, and reports a match as:

```
LEAK <path>:<line> surface=<surface> hash_prefix=<first 12 hex chars>
```

That is the complete match record: file path, line number and hash prefix.
No plaintext blocked name appears in the guard's source, its stdout, its
stderr or any log line it writes.

## Surfaces

One scan implementation covers every surface. The default surface list is:

| Surface | Path |
| --- | --- |
| code | `src` |
| scripts | `scripts` |
| prompts | `prompts` |
| logs | `logs` |
| context-bundles | `context` |
| docs | `docs` |

Surfaces that do not exist in a given checkout are skipped, so the same
invocation works on a partial tree. `--surface NAME=PATH` (repeatable)
overrides the list; there is no per-surface code path to keep in sync.

## Exit codes

| Code | Meaning |
| --- | --- |
| `0` | clean tree; report states files scanned and hashes compared |
| `1` | at least one blocked hash found; gate must block |
| `2` | guard could not run (missing/empty/invalid hash list, unreadable target) |

Exit code `2` is deliberately distinct from `1`: a guard that cannot load its
hash list must never be mistaken for a clean tree. An empty hash list is a
configuration error for the same reason.

## Verification

```bash
python3 scripts/entity_leak_guard.py --root .
```

Expected on a clean tree:

```
entity_leak_guard: clean (N files scanned, M hashes compared)
```

To prove the guard blocks, inject a token whose SHA-256 is in the blocked
list into a scratch file under a scanned surface and re-run; the guard exits
`1` and prints only the path, line and hash prefix.

## Integration

The guard is wired as a hard blocking gate into `scripts/audit_pr.py` and the
local verification runner. Both consume the exit code; neither parses the
report text.
