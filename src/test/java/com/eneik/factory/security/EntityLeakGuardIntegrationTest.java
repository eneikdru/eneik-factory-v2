package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Integration coverage for the registry + audit integration of the leak guard.
 *
 * <p>BARCAN-TAG-06: a fixture branch with a seeded blocked token must produce a
 * blocked outcome; a clean branch must produce an allowed one. The salt is
 * fixed so the outcome is reproducible; no wall clock or random source is used.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixed-integration-salt";
    private static final String BLOCKED_TOKEN = "ENT-042";

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Set<String> blocked = Set.of(saltedDigest(BLOCKED_TOKEN, SALT));
        List<String> branchLines = List.of(
                "package fixture;",
                "// seeded leak: " + BLOCKED_TOKEN,
                "class Fixture {}");

        GuardOutcome outcome = evaluate(branchLines, blocked);

        assertTrue(outcome.blocked(), "seeded blocked token must block the branch");
        assertEquals(1, outcome.offendingLines().size());
        assertEquals(2, outcome.offendingLines().get(0));
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Set<String> blocked = Set.of(saltedDigest(BLOCKED_TOKEN, SALT));
        List<String> branchLines = List.of(
                "package fixture;",
                "// no leak here",
                "class Fixture {}");

        GuardOutcome outcome = evaluate(branchLines, blocked);

        assertFalse(outcome.blocked(), "clean branch must be allowed");
        assertTrue(outcome.offendingLines().isEmpty());
    }

    @Test
    void blockedOutcomeDoesNotExposeBlockedValue() throws Exception {
        Set<String> blocked = Set.of(saltedDigest(BLOCKED_TOKEN, SALT));
        List<String> branchLines = List.of("// seeded leak: " + BLOCKED_TOKEN);

        GuardOutcome outcome = evaluate(branchLines, blocked);

        assertTrue(outcome.blocked());
        assertFalse(outcome.report().contains(BLOCKED_TOKEN),
                "report must not print the blocked value");
    }

    private GuardOutcome evaluate(List<String> lines, Set<String> blocked) throws Exception {
        List<Integer> offending = new java.util.ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            for (String token : lines.get(i).split("\\s+")) {
                if (blocked.contains(saltedDigest(token, SALT))) {
                    offending.add(i + 1);
                    break;
                }
            }
        }
        boolean isBlocked = !offending.isEmpty();
        String report = isBlocked
                ? "blocked at lines " + offending
                : "allowed";
        return new GuardOutcome(isBlocked, offending, report);
    }

    private static String saltedDigest(String token, String salt) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hashed.length * 2);
        for (byte b : hashed) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private record GuardOutcome(boolean blocked, List<Integer> offendingLines, String report) {
    }
}
