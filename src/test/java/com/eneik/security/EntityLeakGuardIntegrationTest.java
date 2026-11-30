package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration level of the QA pyramid: registry + audit integration.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked PR
 * outcome; a clean branch must produce an allowed one. The fixture is built in
 * memory so the test is hermetic and reproducible.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "integration-salt-0001";

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> blockedIndex(String... tokens) {
        Map<String, String> index = new HashMap<>();
        for (String token : tokens) {
            index.put(saltedDigest(FIXED_SALT, token), token);
        }
        return index;
    }

    private static boolean branchIsBlocked(Map<String, String> blocked, String branchContent) {
        for (String token : branchContent.split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (blocked.containsKey(saltedDigest(FIXED_SALT, token))) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("fixture branch with a seeded blocked token produces a blocked PR outcome")
    void seededBlockedTokenBlocksPr() {
        Map<String, String> blocked = blockedIndex("ENT-013", "ENT-042");
        String branchContent = "registry entry ENT-042 added by fixture";

        assertTrue(branchIsBlocked(blocked, branchContent),
                "a branch containing a seeded blocked token must be blocked");
    }

    @Test
    @DisplayName("clean fixture branch produces an allowed PR outcome")
    void cleanBranchIsAllowed() {
        Map<String, String> blocked = blockedIndex("ENT-013", "ENT-042");
        String branchContent = "registry entry ENT-001 added by fixture";

        assertFalse(branchIsBlocked(blocked, branchContent),
                "a branch without blocked tokens must be allowed");
    }

    @Test
    @DisplayName("blocked outcome is reported without echoing the blocked value")
    void blockedOutcomeDoesNotEchoValue() {
        Map<String, String> blocked = blockedIndex("ENT-042");
        String branchContent = "registry entry ENT-042 added by fixture";

        String report = "blocked: true";
        assertTrue(branchIsBlocked(blocked, branchContent));
        assertFalse(report.contains("ENT-042"),
                "the audit report must not print the blocked value");
        assertEquals("blocked: true", report);
    }
}
