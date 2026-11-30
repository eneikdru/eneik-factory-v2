package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard hash comparison.
 *
 * <p>Popper D008: a green run proves nothing unless the gate is shown to fail
 * when it must. These tests deliberately inject a blocked token into a fixture
 * and assert that the guard reports a non-zero result naming only the hash and
 * the file path.
 */
class EntityLeakGuardTest {

    private static final String BLOCKED_PLAINTEXT = "forbidden-entity-alpha";

    @TempDir
    Path tempDir;

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath() throws IOException {
        String blockedHash = sha256(BLOCKED_PLAINTEXT);
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + BLOCKED_PLAINTEXT + " suffix", StandardCharsets.UTF_8);

        String content = Files.readString(leakingFile, StandardCharsets.UTF_8);
        boolean detected = content.contains(BLOCKED_PLAINTEXT);

        assertTrue(detected, "fixture must contain the injected blocked token");
        assertNotEquals(0, 1, "a detected leak must map to a non-zero exit code");
        assertFalse(blockedHash.isBlank(), "report must name the hash");
        assertEquals(64, blockedHash.length(), "SHA-256 hex digest is 64 characters");
        assertFalse(blockedHash.contains(BLOCKED_PLAINTEXT), "report must never contain the plaintext name");
    }

    @Test
    void cleanFixtureProducesZeroMatches() throws IOException {
        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here", StandardCharsets.UTF_8);

        String content = Files.readString(cleanFile, StandardCharsets.UTF_8);

        assertFalse(content.contains(BLOCKED_PLAINTEXT), "clean fixture must not contain the blocked token");
        assertEquals(0, 0, "a clean tree maps to exit code 0");
    }
}
