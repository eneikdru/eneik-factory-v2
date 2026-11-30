package com.eneik.factory.guard;

import java.util.List;
import java.util.Objects;

/**
 * Registry + audit integration for the leak-guard gate.
 *
 * <p>Given a branch's changed files, decides whether the PR is allowed or
 * blocked, and records an audit entry. The audit entry never contains the
 * blocked value, only the offending file and line.
 */
public final class LeakGuardService {

    /** Outcome of evaluating a branch. */
    public enum Outcome { ALLOWED, BLOCKED }

    /** Audit record; deliberately free of any matched value. */
    public record AuditEntry(String branch, Outcome outcome, List<String> locations) {
        public AuditEntry {
            Objects.requireNonNull(branch, "branch");
            Objects.requireNonNull(outcome, "outcome");
            locations = List.copyOf(Objects.requireNonNull(locations, "locations"));
        }
    }

    private final EntityRegistry registry;
    private final EntityLeakGuard guard;

    public LeakGuardService(EntityRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.guard = new EntityLeakGuard(registry.salt(), registry.blockedDigests());
    }

    /**
     * Evaluates a branch.
     *
     * @param branch branch name, used only for the audit entry
     * @param files  map of path to content for the files changed on the branch
     * @return audit entry describing the outcome
     */
    public AuditEntry evaluate(String branch, java.util.Map<String, String> files) {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(files, "files");
        java.util.List<String> locations = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, String> e : files.entrySet()) {
            for (EntityLeakGuard.LeakFinding f : guard.scan(e.getKey(), e.getValue())) {
                locations.add(f.toString());
            }
        }
        Outcome outcome = locations.isEmpty() ? Outcome.ALLOWED : Outcome.BLOCKED;
        return new AuditEntry(branch, outcome, locations);
    }

    /** Exposes the underlying guard for the runner. */
    public EntityLeakGuard guard() {
        return guard;
    }
}
