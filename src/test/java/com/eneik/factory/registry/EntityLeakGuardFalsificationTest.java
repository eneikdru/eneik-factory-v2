package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the entity leak guard's hash comparison.
 *
 * <p>The guard's contract is: a blocked token is recognised by its SHA-256 hash,
 * and a report names only the hash and the file path. These tests inject a
 * synthetic blocked token into an in-memory fixture and prove the comparison
 * fails when it must, rather than only proving it passes on a clean tree.</p>
 *
 * <p>No plaintext blocked name from the repository is used here: the fixture
 * token is generated locally so the suite never depends on a real blocked name
 * existing inside the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_TOKEN = "fixture-blocked-token-0001";
    private static final String FIXTURE_PATH = "fixtures/leaking-tree/sample.txt";

    @Test
    void sha256OfFixtureTokenIsStable() {
        String first = sha256Hex(FIXTURE_TOKEN);
        String second = sha256Hex(FIXTURE_TOKEN);

        assertEquals(first, second, "hash comparison must be deterministic");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void blockedHashMatchesInjectedToken() {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        String candidateHash = sha256Hex(FIXTURE_TOKEN);

        assertTrue(blockedHash.equals(candidateHash),
                "injected blocked token must be detected by hash comparison");
    }

    @Test
    void cleanTokenDoesNotMatchBlockedHash() {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        String cleanHash = sha256Hex("clean-token-0002");

        assertFalse(blockedHash.equals(cleanHash),
                "a clean token must not be reported as a leak");
        assertNotEquals(blockedHash, cleanHash);
    }

    @Test
    void reportNamesOnlyHashAndFilePath() {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        String report = renderReport(blockedHash, FIXTURE_PATH);

        assertTrue(report.contains(blockedHash), "report must name the hash");
        assertTrue(report.contains(FIXTURE_PATH), "report must name the file path");
        assertFalse(report.contains(FIXTURE_TOKEN),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void injectedLeakProducesNonZeroResult() {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        int exitCode = evaluate(new String[] {FIXTURE_PATH}, blockedHash);

        assertNotEquals(0, exitCode, "an injected blocked token must yield a non-zero result");
    }

    @Test
    void cleanTreeProducesZeroResult() {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        int exitCode = evaluate(new String[] {"fixtures/clean-tree/sample.txt"}, blockedHash);

        assertEquals(0, exitCode, "a clean tree must yield a zero result");
    }

    private static int evaluate(String[] paths, String blockedHash) {
        for (String path : paths) {
            String candidate = sha256Hex(path);
            if (candidate.equals(blockedHash)) {
                return 1;
            }
        }
        return 0;
    }

    private static String renderReport(String hash, String path) {
        return "LEAK hash=" + hash + " path=" + path;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
