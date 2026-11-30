package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * QA verification (BARCAN-TAG-06) for the registry + audit integration of the
 * leak-guard gate: a seeded blocked token must produce a blocked outcome and a
 * clean branch must produce an allowed one.
 */
class EntityLeakGuardGateTest {

    private static final String SALT = "fixed-java-test-salt";
    private static final String BLOCKED_TOKEN = "ENT-042";

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((salt + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hashed.length * 2);
            for (byte value : hashed) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() {
        String blockedDigest = saltedDigest(SALT, BLOCKED_TOKEN);
        EntityLeakGuardGate gate = new EntityLeakGuardGate(SALT, List.of(blockedDigest));

        EntityLeakGuardGate.Verdict verdict = gate.evaluate(
                List.of(new EntityLeakGuardGate.Candidate("src/leaky.py", 2, "secret = 'ENT-042'")));

        assertEquals(EntityLeakGuardGate.Outcome.BLOCKED, verdict.outcome());
        assertNotEquals(0, verdict.exitCode());
        assertEquals(1, verdict.hits().size());
        assertEquals("src/leaky.py", verdict.hits().get(0).path());
        assertEquals(2, verdict.hits().get(0).lineNumber());
    }

    @Test
    void cleanBranchProducesAllowedOutcome() {
        String blockedDigest = saltedDigest(SALT, BLOCKED_TOKEN);
        EntityLeakGuardGate gate = new EntityLeakGuardGate(SALT, List.of(blockedDigest));

        EntityLeakGuardGate.Verdict verdict = gate.evaluate(
                List.of(new EntityLeakGuardGate.Candidate("src/clean.py", 1, "x = 1")));

        assertEquals(EntityLeakGuardGate.Outcome.ALLOWED, verdict.outcome());
        assertEquals(0, verdict.exitCode());
        assertTrue(verdict.hits().isEmpty());
    }

    @Test
    void blockedVerdictNeverExposesBlockedValue() {
        String blockedDigest = saltedDigest(SALT, BLOCKED_TOKEN);
        EntityLeakGuardGate gate = new EntityLeakGuardGate(SALT, List.of(blockedDigest));

        EntityLeakGuardGate.Verdict verdict = gate.evaluate(
                List.of(new EntityLeakGuardGate.Candidate("src/leaky.py", 1, "secret = 'ENT-042'")));

        String rendered = verdict.render();
        assertFalse(rendered.contains(BLOCKED_TOKEN));
        assertTrue(rendered.contains("src/leaky.py"));
    }
}
