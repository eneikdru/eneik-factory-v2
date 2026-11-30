#!/usr/bin/env python3
"""Entity leak guard: blocks PRs that leak blocked hash tokens.

Reads a list of blocked tokens from docs/factory-2.0/ONTOLOGY_ENTITIES.json
(optional "blocked_tokens" key) or from --tokens, then scans the given paths.
Returns non-zero if any blocked token is found.
"""

import argparse
import json
import os
import sys

DEFAULT_REGISTRY = os.path.join("docs", "factory-2.0", "ONTOLOGY_ENTITIES.json")


def load_blocked_tokens(registry_path):
    if not os.path.isfile(registry_path):
        return []
    with open(registry_path, "r", encoding="utf-8") as handle:
        data = json.load(handle)
    return list(data.get("blocked_tokens", []))


def iter_files(paths):
    for path in paths:
        if os.path.isfile(path):
            yield path
        elif os.path.isdir(path):
            for root, _dirs, files in os.walk(path):
                for name in files:
                    yield os.path.join(root, name)


def scan(paths, tokens):
    hits = []
    for file_path in iter_files(paths):
        try:
            with open(file_path, "r", encoding="utf-8", errors="ignore") as handle:
                content = handle.read()
        except OSError:
            continue
        for token in tokens:
            if token and token in content:
                hits.append((file_path, token))
    return hits


def main(argv=None):
    parser = argparse.ArgumentParser(description="Block leaked hash tokens.")
    parser.add_argument("paths", nargs="*", default=["src", "scripts", "docs"])
    parser.add_argument("--registry", default=DEFAULT_REGISTRY)
    parser.add_argument("--tokens", nargs="*", default=[])
    args = parser.parse_args(argv)

    tokens = list(args.tokens) + load_blocked_tokens(args.registry)
    if not tokens:
        print("entity_leak_guard: no blocked tokens configured, nothing to check")
        return 0

    hits = scan(args.paths, tokens)
    if hits:
        for file_path, token in hits:
            print("entity_leak_guard: blocked token %r found in %s" % (token, file_path))
        return 1

    print("entity_leak_guard: clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
