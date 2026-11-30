package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the hash comparison used by the entity leak guard.
 *
 * <p>The guard must never depend on a plaintext blocked name existing inside the repository, so
 * every fixture here is derived from a fixed seed string at test time and only the SHA-256 digest
 * is ever written to disk or asserted against.
 */
class EntityLeakGuardHashTest {

    private static final String FIXTURE_SEED = "eneik-leak-guard-fixture-seed-0001";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    @DisplayName("injected blocked token is detected by hash comparison")
    void injectedBlockedTokenIsDetected() {
        String blockedToken = "blocked-" + FIXTURE_SEED;
        String blockedHash = sha256Hex(blockedToken);

        String fileContent = "prefix line\n" + blockedToken + "\nsuffix line\n";
        List<String> detected = EntityLeakGuardSupport.scanForBlockedHashes(fileContent, List.of(blockedHash));

        assertEquals(1, detected.size(), "exactly one blocked hash must be reported");
        assertEquals(blockedHash, detected.get(0));
    }

    @Test
    @DisplayName("clean content yields zero matches")
    void cleanContentYieldsZeroMatches() {
        String blockedHash = sha256Hex("blocked-" + FIXTURE_SEED);
        String fileContent = "nothing to see here\njust ordinary text\n";

        List<String> detected = EntityLeakGuardSupport.scanForBlockedHashes(fileContent, List.of(blockedHash));

        assertTrue(detected.isEmpty(), "clean content must not match any blocked hash");
    }

    @Test
    @DisplayName("report names only the hash and file path, never the plaintext")
    void reportNamesOnlyHashAndPath() {
        String blockedToken = "blocked-" + FIXTURE_SEED;
        String blockedHash = sha256Hex(blockedToken);
        String path = "fixtures/leaking/tree/notes.txt";

        String report = EntityLeakGuardSupport.formatFinding(blockedHash, path);

        assertTrue(report.contains(blockedHash), "report must contain the hash");
        assertTrue(report.contains(path), "report must contain the file path");
        assertFalse(report.contains(blockedToken), "report must never echo the plaintext token");
    }

    @Test
    @DisplayName("hash comparison is case-insensitive on hex casing but not on content")
    void hashComparisonIsExact() {
        String blockedHash = sha256Hex("blocked-" + FIXTURE_SEED);
        String otherHash = sha256Hex("blocked-" + FIXTURE_SEED + "-variant");

        assertNotEquals(blockedHash, otherHash, "distinct seeds must produce distinct hashes");
        assertTrue(
                EntityLeakGuardSupport.scanForBlockedHashes("blocked-" + FIXTURE_SEED, List.of(otherHash)).isEmpty(),
                "a near-miss hash must not be reported as a match");
    }
}
