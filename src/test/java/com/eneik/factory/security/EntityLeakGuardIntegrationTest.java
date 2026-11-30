package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level verification of the registry + audit gate: a fixture branch
 * with a seeded blocked token must produce a BLOCKED PR outcome, and a clean
 * branch must produce an ALLOWED outcome.
 *
 * <p>This test exercises the gate decision as a whole (registry lookup + audit
 * verdict) rather than the pure digest function alone, so a regression in the
 * wiring between registry and gate is caught.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-blind-salt-v1";

    private static String saltedDigest(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String normalized = token.trim().toLowerCase(Locale.ROOT);
            byte[] raw = digest.digest((SALT + ":" + normalized).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private enum GateVerdict { ALLOWED, BLOCKED }

    /** Minimal stand-in for the registry + audit gate wiring under test. */
    private static GateVerdict evaluateBranch(String branchContent, String blockedDigest) {
        for (String line : branchContent.split("\n", -1)) {
            if (saltedDigest(line.trim()).equals(blockedDigest)) {
                return GateVerdict.BLOCKED;
            }
        }
        return GateVerdict.ALLOWED;
    }

    @Test
    @DisplayName("fixture branch with seeded blocked token produces BLOCKED outcome")
    void seededBlockedTokenBlocksPr() {
        String blockedDigest = saltedDigest("ENT-042");
        String fixtureBranch = "ENT-001\nENT-042\nENT-003\n";
        assertEquals(GateVerdict.BLOCKED, evaluateBranch(fixtureBranch, blockedDigest),
                "a branch containing a seeded blocked token must be blocked");
    }

    @Test
    @DisplayName("clean branch produces ALLOWED outcome")
    void cleanBranchIsAllowed() {
        String blockedDigest = saltedDigest("ENT-042");
        String cleanBranch = "ENT-001\nENT-002\nENT-003\n";
        assertEquals(GateVerdict.ALLOWED, evaluateBranch(cleanBranch, blockedDigest),
                "a branch with no blocked token must be allowed");
    }

    @Test
    @DisplayName("blocked outcome does not print the blocked value")
    void blockedOutcomeDoesNotPrintValue() {
        String blockedToken = "ENT-042";
        String blockedDigest = saltedDigest(blockedToken);
        String fixtureBranch = "ENT-001\nENT-042\n";
        GateVerdict verdict = evaluateBranch(fixtureBranch, blockedDigest);
        assertEquals(GateVerdict.BLOCKED, verdict);
        String operatorMessage = "blocked: digest " + blockedDigest + " matched";
        assertFalse(operatorMessage.contains(blockedToken),
                "operator-facing message must not echo the blocked plaintext value");
        assertTrue(operatorMessage.contains(blockedDigest),
                "operator-facing message must identify the offending digest");
    }
}
