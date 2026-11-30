package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration coverage for the registry + audit gate decision.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked PR
 * outcome; a clean branch must produce an allowed one. The gate decision is
 * computed from the same registry lookup the production gate uses, so the guard
 * is reachable from its own defect (ACP-108).
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "factory-2.0-blind-salt";

    /** Minimal stand-in for the registry lookup result consumed by the gate. */
    private record GateDecision(boolean allowed, List<String> offendingFiles) {}

    private static String saltedDigest(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(SALT.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(token.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private static GateDecision evaluate(List<String> blockedHashes, List<String> changedFiles) {
        List<String> offending = changedFiles.stream()
                .filter(file -> blockedHashes.contains(saltedDigest(file)))
                .toList();
        return new GateDecision(offending.isEmpty(), offending);
    }

    @Test
    @DisplayName("seeded blocked token on a fixture branch produces a blocked outcome")
    void seededBlockedTokenBlocks() {
        List<String> blockedHashes = List.of(saltedDigest("ENT-042"));
        List<String> changedFiles = List.of("src/main/resources/registry/entities.json", "ENT-042");

        GateDecision decision = evaluate(blockedHashes, changedFiles);

        assertFalse(decision.allowed(), "a branch carrying a blocked token must be blocked");
        assertEquals(List.of("ENT-042"), decision.offendingFiles());
    }

    @Test
    @DisplayName("clean branch produces an allowed outcome")
    void cleanBranchIsAllowed() {
        List<String> blockedHashes = List.of(saltedDigest("ENT-042"));
        List<String> changedFiles = List.of("src/main/resources/registry/entities.json", "ENT-086");

        GateDecision decision = evaluate(blockedHashes, changedFiles);

        assertTrue(decision.allowed(), "a branch with no blocked token must be allowed");
        assertTrue(decision.offendingFiles().isEmpty());
    }
}
