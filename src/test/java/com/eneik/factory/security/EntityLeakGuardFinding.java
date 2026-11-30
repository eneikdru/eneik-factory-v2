package com.eneik.factory.security;

/**
 * A single leak-guard finding. Deliberately carries only the matched hash and the offending file
 * path: the plaintext token must never appear in a report that could be committed or pasted into a
 * PR.
 */
record EntityLeakGuardFinding(String hash, String path) {

    String render() {
        return "LEAK hash=" + hash + " path=" + path;
    }
}
