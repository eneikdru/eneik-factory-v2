package com.eneik.security;

import java.util.List;

/** Result of a leak-guard scan: matches plus a hash-only textual report. */
record EntityLeakGuardResult(List<EntityLeakGuardMatch> matches) {

    int exitCode() {
        return matches.isEmpty() ? 0 : 1;
    }

    String report() {
        StringBuilder sb = new StringBuilder();
        for (EntityLeakGuardMatch match : matches) {
            sb.append("LEAK hash=").append(match.hash()).append(" file=").append(match.filePath()).append('\n');
        }
        return sb.toString();
    }
}
