package com.eneik.factory.security;

import java.util.List;

/** Aggregated outcome of a leak-guard scan. */
final class EntityLeakGuardResult {

    private final List<EntityLeakGuardFinding> findings;

    EntityLeakGuardResult(List<EntityLeakGuardFinding> findings) {
        this.findings = List.copyOf(findings);
    }

    List<EntityLeakGuardFinding> findings() {
        return findings;
    }

    boolean isClean() {
        return findings.isEmpty();
    }

    int exitCode() {
        return findings.isEmpty() ? 0 : 1;
    }

    String render() {
        StringBuilder sb = new StringBuilder();
        for (EntityLeakGuardFinding finding : findings) {
            sb.append(finding.render()).append('\n');
        }
        return sb.toString();
    }
}
