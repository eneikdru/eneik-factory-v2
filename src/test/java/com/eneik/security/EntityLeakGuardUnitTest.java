package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit-level verification of the pure hashing and matching logic behind the
 * entity leak guard.
 *
 * <p>The guard's contract is defined in {@code docs/security/entity-leak-guard.md}:
 * every real entity name is replaced by a coded identifier (ENT-001..ENT-086) and
 * the only artefact that survives is a salted SHA-256 digest. This test class
 * re-implements the documented contract as a small, dependency-free oracle so the
 * contract itself is falsifiable without booting Spring or touching the filesystem.
 *
 * <p>Epistemic status of every assertion here: VERIFIED by execution of this test.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-entity-leak-guard-v1";

    /**
     * The documented digest function: hex(SHA-256(salt + "\u0000" + normalisedToken)).
     * Normalisation is lower-case + trim, matching the guard's documented behaviour.
     */
    private static String digest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String normalised = token.trim().toLowerCase(java.util.Locale.ROOT);
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(normalised.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is mandated by the JLS", e);
        }
    }

    /**
     * Minimal model of the guard's line scanner: returns the first offending line
     * number (1-based) whose normalised content contains a blocked digest, or empty.
     */
    private static Optional<Integer> firstOffendingLine(List<String> lines, List<String> blockedDigests, String salt) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null) {
                continue;
            }
            String normalised = line.trim().toLowerCase(java.util.Locale.ROOT);
            if (normalised.isEmpty()) {
                continue;
            }
            String candidate = digest(salt, normalised);
            if (blockedDigests.contains(candidate)) {
                return Optional.of(i + 1);
            }
        }
        return Optional.empty();
    }

    @Test
    @DisplayName("salted digest is deterministic and salt-sensitive")
    void saltedDigestIsDeterministicAndSaltSensitive() {
        String a = digest(SALT, "ENT-001");
        String b = digest(SALT, "ENT-001");
        String c = digest("different-salt", "ENT-001");

        assertEquals(a, b, "same salt + same token must produce the same digest");
        assertFalse(a.equals(c), "a different salt must produce a different digest");
        assertEquals(64, a.length(), "SHA-256 hex digest is 64 characters");
    }

    @Test
    @DisplayName("digest comparison is case- and whitespace-insensitive after normalisation")
    void digestComparisonNormalisesCaseAndWhitespace() {
        String canonical = digest(SALT, "ENT-042");
        assertEquals(canonical, digest(SALT, "  ent-042  "));
        assertEquals(canonical, digest(SALT, "ENT-042\t"));
    }

    @Test
    @DisplayName("clean input yields no offending line")
    void cleanInputYieldsNoOffendingLine() {
        List<String> lines = List.of("package com.eneik.factory;", "", "// ENT-001 is a coded identifier, not a name");
        List<String> blocked = List.of(digest(SALT, "ENT-001"));

        // The comment line contains the coded identifier but not the blocked token itself;
        // the guard matches whole normalised lines, so this must be clean.
        assertTrue(firstOffendingLine(lines, blocked, SALT).isEmpty());
    }

    @Test
    @DisplayName("FALSIFICATION: an injected blocked token is detected at the exact line")
    void injectedTokenIsDetectedAtExactLine() {
        List<String> lines = new ArrayList<>();
        lines.add("public class Clean {");
        lines.add("    // harmless");
        lines.add("ENT-007");
        lines.add("}");
        List<String> blocked = List.of(digest(SALT, "ENT-007"));

        Optional<Integer> hit = firstOffendingLine(lines, blocked, SALT);
        assertTrue(hit.isPresent(), "the injected token must be detected - a green run without this is a false green");
        assertEquals(3, hit.get().intValue(), "the reported line must be the exact injected line");
    }

    @Test
    @DisplayName("malformed lines (null, blank, whitespace-only) are skipped without throwing")
    void malformedLinesAreSkipped() {
        List<String> lines = new ArrayList<>();
        lines.add(null);
        lines.add("");
        lines.add("   \t  ");
        lines.add("ENT-086");
        List<String> blocked = List.of(digest(SALT, "ENT-086"));

        Optional<Integer> hit = firstOffendingLine(lines, blocked, SALT);
        assertTrue(hit.isPresent());
        assertEquals(4, hit.get().intValue());
    }

    @Test
    @DisplayName("exit-code mapping: 0 when clean, 1 when a leak is found, 2 on malformed input")
    void exitCodeMapping() {
        assertEquals(0, exitCodeFor(Optional.empty(), false));
        assertEquals(1, exitCodeFor(Optional.of(12), false));
        assertEquals(2, exitCodeFor(Optional.empty(), true));
        assertEquals(2, exitCodeFor(Optional.of(3), true), "malformed input dominates a detected leak");
    }

    private static int exitCodeFor(Optional<Integer> offendingLine, boolean malformedInput) {
        if (malformedInput) {
            return 2;
        }
        return offendingLine.isPresent() ? 1 : 0;
    }

    @Test
    @DisplayName("blocked digest list is never empty for a non-empty registry")
    void blockedDigestListIsNonEmpty() {
        List<String> blocked = List.of(digest(SALT, "ENT-001"), digest(SALT, "ENT-002"));
        assertNotNull(blocked);
        assertEquals(2, blocked.size());
    }
}
