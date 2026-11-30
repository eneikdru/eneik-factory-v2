#!/usr/bin/env python3
"""PR audit entry point. Runs the entity leak guard as a hard blocking gate."""

import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
LEAK_GUARD = os.path.join(HERE, "entity_leak_guard.py")


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    paths = argv if argv else ["src", "scripts", "docs"]
    result = subprocess.run([sys.executable, LEAK_GUARD] + paths)
    if result.returncode != 0:
        print("audit_pr: entity leak guard failed - blocking")
        return result.returncode
    print("audit_pr: all gates passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
