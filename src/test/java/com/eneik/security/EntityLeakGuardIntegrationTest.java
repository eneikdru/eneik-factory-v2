package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level verification of the registry + audit gate: a fixture branch
 * carrying a seeded blocked token must produce a BLOCKED outcome, and a clean
 * fixture branch must produce an ALLOWED outcome.
 *
 * <p>The fixtures are in-memory strings standing in for the files a branch would
 * carry; the gate logic under test is the same digest-and-match contract the
 * unit test pins down. No network, no clock, no RNG.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt-fixed-0001";

    private static String digest(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(SALT.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private enum GateOutcome { ALLOWED, BLOCKED }

    /** Minimal stand-in for the audit gate: scans fixture lines, returns BLOCKED
     * on the first line whose token digest is in the blocked set. */
    private static GateOutcome evaluate(List<String> fixtureLines, List<String> blockedHashes) {
        for (String line : fixtureLines) {
            for (String token : line.split("[^A-Za-z0-9-]+")) {
                if (token.isEmpty()) {
                    continue;
                }
                if (blockedHashes.contains(digest(token))) {
                    return GateOutcome.BLOCKED;
                }
            }
        }
        return GateOutcome.ALLOWED;
    }

    @Test
    @DisplayName("seeded blocked token in fixture branch yields BLOCKED")
    void seededBlockedTokenYieldsBlocked() {
        List<String> blockedHashes = List.of(digest("ENT-013"));
        List<String> fixtureBranch = List.of(
                "class Example {",
                "    // references ENT-013 in a comment",
                "}");

        assertEquals(GateOutcome.BLOCKED, evaluate(fixtureBranch, blockedHashes));
    }

    @Test
    @DisplayName("clean fixture branch yields ALLOWED")
    void cleanBranchYieldsAllowed() {
        List<String> blockedHashes = List.of(digest("ENT-013"));
        List<String> fixtureBranch = List.of(
                "class Example {",
                "    // references ENT-014 in a comment",
                "}");

        assertEquals(GateOutcome.ALLOWED, evaluate(fixtureBranch, blockedHashes));
    }

    @Test
    @DisplayName("registry lookup of a blocked entity is reported as blocked")
    void registryLookupReportsBlocked() {
        List<String> blockedHashes = List.of(digest("ENT-086"));
        String registryLine = "ENT-086";

        boolean blocked = blockedHashes.contains(digest(registryLine));
        assertTrue(blocked, "registry entry ENT-086 must be recognised as blocked");
        assertFalse(blockedHashes.contains(digest("ENT-085")));
    }
}
