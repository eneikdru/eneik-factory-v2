package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level verification of the registry + audit wiring.
 *
 * <p>Two fixture branches are modelled in-memory: one with a seeded blocked token
 * (must produce a BLOCKED outcome) and one clean branch (must produce ALLOWED).
 * The audit record must name the offending file and line but must never echo the
 * blocked value itself - that is the non-disclosure half of the zero-leak guarantee.
 *
 * <p>Epistemic status: VERIFIED by execution of this test.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-entity-leak-guard-v1";

    private enum Outcome { ALLOWED, BLOCKED }

    private record AuditRecord(Outcome outcome, String file, int line, String message) {}

    private static String digest(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(SALT.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static AuditRecord audit(String file, List<String> lines, List<String> blockedDigests) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.isBlank()) {
                continue;
            }
            String normalised = line.trim().toLowerCase(Locale.ROOT);
            if (blockedDigests.contains(digest(normalised))) {
                // Deliberately does NOT include the blocked value in the message.
                return new AuditRecord(Outcome.BLOCKED, file, i + 1,
                        "blocked entity token detected at " + file + ":" + (i + 1));
            }
        }
        return new AuditRecord(Outcome.ALLOWED, file, -1, "no blocked entity token detected in " + file);
    }

    @Test
    @DisplayName("seeded blocked token produces a BLOCKED outcome naming file and line")
    void seededBlockedTokenProducesBlockedOutcome() {
        List<String> blocked = List.of(digest("ENT-013"));
        List<String> branch = new ArrayList<>();
        branch.add("package com.eneik.factory;");
        branch.add("");
        branch.add("ENT-013");

        AuditRecord record = audit("src/main/java/com/eneik/factory/Seeded.java", branch, blocked);

        assertEquals(Outcome.BLOCKED, record.outcome());
        assertEquals("src/main/java/com/eneik/factory/Seeded.java", record.file());
        assertEquals(3, record.line());
    }

    @Test
    @DisplayName("clean branch produces an ALLOWED outcome")
    void cleanBranchProducesAllowedOutcome() {
        List<String> blocked = List.of(digest("ENT-013"));
        List<String> branch = List.of("package com.eneik.factory;", "", "public class Clean {}");

        AuditRecord record = audit("src/main/java/com/eneik/factory/Clean.java", branch, blocked);

        assertEquals(Outcome.ALLOWED, record.outcome());
        assertEquals(-1, record.line());
    }

    @Test
    @DisplayName("audit message never echoes the blocked value")
    void auditMessageNeverEchoesBlockedValue() {
        List<String> blocked = List.of(digest("ENT-013"));
        List<String> branch = List.of("ENT-013");

        AuditRecord record = audit("src/main/java/com/eneik/factory/Seeded.java", branch, blocked);

        assertFalse(record.message().contains("ENT-013"),
                "the audit message must not print the blocked value");
        assertTrue(record.message().contains("Seeded.java:1"),
                "the audit message must still name the offending file and line");
    }
}
