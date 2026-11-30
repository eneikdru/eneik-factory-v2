# Leaking tree fixture

This directory is a deliberately leaking tree used by the entity leak guard
falsification tests. It contains a blocked hash token (not a plaintext blocked
name) so that the guard must detect it and refuse the PR step.

The token below is a SHA-256 hex digest that is present in
`docs/factory-2.0/blocked_hashes.json`. It is a hash, not a plaintext blocked
name, so no test depends on a plaintext blocked name existing in the repository.

blocked-token: 6b86b273ff34fce19d6b804eff5a3f5747ada4eaa22f1d49c01e52ddb7875b4b
