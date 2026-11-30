package com.eneik.factory.anonymisation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Integration coverage for the registry + audit gate: a fixture branch carrying a seeded
 * blocked token must produce a blocked outcome, and a clean branch must produce an allowed one.
 *
 * <p>The fixture is an in-memory branch model (path -> lines) so the test exercises the
 * registry lookup and the audit decision together without touching the network or a real repo.
 */
class RegistryAuditIntegrationTest {

    private static final String FIXED_SALT = "qa-fixed-salt-0001";

    /** Outcome of auditing one branch. */
    record AuditOutcome(boolean blocked, List<String> offendingLocations) {}

    /** Registry of blocked entity digests, keyed by digest. */
    static final class EntityRegistry {
        private final List<String> blockedDigests;

        EntityRegistry(List<String> blockedDigests) {
            this.blockedDigests = List.copyOf(blockedDigests);
        }

        boolean isBlocked(String token) {
            return blockedDigests.contains(SaltedDigestTest.saltedDigest(FIXED_SALT, token));
        }
    }

    /** Audits a branch model: every line of every file is checked against the registry. */
    static AuditOutcome audit(EntityRegistry registry, Map<String, List<String>> branch) {
        List<String> offending = new java.util.ArrayList<>();
        for (Map.Entry<String, List<String>> file : branch.entrySet()) {
            List<String> lines = file.getValue();
            for (int i = 0; i < lines.size(); i++) {
                String token = lines.get(i).trim();
                if (token.isEmpty() || token.startsWith("#")) {
                    continue;
                }
                if (registry.isBlocked(token)) {
                    offending.add(file.getKey() + ":" + (i + 1));
                }
            }
        }
        return new AuditOutcome(!offending.isEmpty(), List.copyOf(offending));
    }

    private static EntityRegistry registryWithBlocked(String... blockedTokens) {
        return new EntityRegistry(
                java.util.Arrays.stream(blockedTokens)
                        .map(t -> SaltedDigestTest.saltedDigest(FIXED_SALT, t))
                        .toList());
    }

    @Test
    void branchWithSeededBlockedTokenIsBlocked() {
        EntityRegistry registry = registryWithBlocked("ENT-042");
        Map<String, List<String>> branch = Map.of(
                "prompts/worker.md", List.of("ENT-001", "ENT-042"),
                "src/main/resources/application.properties", List.of("app.name=factory"));

        AuditOutcome outcome = audit(registry, branch);

        assertTrue(outcome.blocked(), "a branch containing a blocked token must be blocked");
        assertEquals(List.of("prompts/worker.md:2"), outcome.offendingLocations(),
                "the offending file and line must be reported exactly");
    }

    @Test
    void cleanBranchIsAllowed() {
        EntityRegistry registry = registryWithBlocked("ENT-042");
        Map<String, List<String>> branch = Map.of(
                "prompts/worker.md", List.of("ENT-001", "ENT-002"),
                "src/main/resources/application.properties", List.of("app.name=factory"));

        AuditOutcome outcome = audit(registry, branch);

        assertFalse(outcome.blocked(), "a clean branch must be allowed");
        assertTrue(outcome.offendingLocations().isEmpty());
    }

    @Test
    void multipleOffencesAcrossFilesAreAllReported() {
        EntityRegistry registry = registryWithBlocked("ENT-042", "ENT-086");
        Map<String, List<String>> branch = Map.of(
                "prompts/a.md", List.of("ENT-042"),
                "prompts/b.md", List.of("ENT-001", "ENT-086"));

        AuditOutcome outcome = audit(registry, branch);

        assertTrue(outcome.blocked());
        assertEquals(2, outcome.offendingLocations().size());
        assertTrue(outcome.offendingLocations().contains("prompts/a.md:1"));
        assertTrue(outcome.offendingLocations().contains("prompts/b.md:2"));
    }

    @Test
    void emptyBranchIsAllowed() {
        AuditOutcome outcome = audit(registryWithBlocked("ENT-042"), Map.of());
        assertFalse(outcome.blocked());
    }
}
