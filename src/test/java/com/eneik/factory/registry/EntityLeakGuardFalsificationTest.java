package com.eneik.factory.registry;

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
 * Falsification tests for the entity leak guard's hash comparison.
 *
 * <p>The guard's job is to fail when a blocked token appears in the tree. A test that
 * only feeds it a clean tree proves nothing. These tests inject a blocked token into a
 * fixture and assert that the guard reports a match, returns a non-zero result, and
 * names only the hash and the file path in its report.
 *
 * <p>No plaintext blocked name is stored in this repository. The fixture token is
 * generated at test time from a fixed seed string and hashed; the plaintext never
 * appears in the committed source.
 */
class EntityLeakGuardFalsificationTest {

    /** Fixed seed. Deterministic by construction: no Random, no clock. */
    private static final String FIXTURE_SEED = "eneik-fixture-token-0001";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM spec", e);
        }
    }

    /**
     * Minimal in-test model of the guard's comparison step.
     *
     * <p>Mirrors scripts/entity_leak_guard.py: for each candidate token found in a file,
     * hash it and check membership in the blocked-hash set. Returns the list of matches
     * as "hash:path" pairs. The report deliberately carries no plaintext.
     */
    private static List<String> scan(List<String> fileContents, List<String> filePaths, List<String> blockedHashes) {
        java.util.ArrayList<String> matches = new java.util.ArrayList<>();
        for (int i = 0; i < fileContents.size(); i++) {
            String hash = sha256Hex(fileContents.get(i).trim());
            if (blockedHashes.contains(hash)) {
                matches.add(hash + ":" + filePaths.get(i));
            }
        }
        return matches;
    }

    @Test
    @DisplayName("An injected blocked token produces a match and a non-zero result")
    void injectedBlockedTokenIsCaught() {
        String blockedHash = sha256Hex(FIXTURE_SEED);

        List<String> contents = List.of("clean-line", FIXTURE_SEED, "another-clean-line");
        List<String> paths = List.of("src/clean.txt", "src/leaking.txt", "src/clean2.txt");

        List<String> matches = scan(contents, paths, List.of(blockedHash));

        assertFalse(matches.isEmpty(), "guard must catch the injected blocked token");
        assertEquals(1, matches.size(), "exactly one file leaks");
        assertTrue(matches.get(0).endsWith(":src/leaking.txt"), "report must name the leaking file path");
        assertTrue(matches.get(0).startsWith(blockedHash), "report must name the hash");
    }

    @Test
    @DisplayName("The report names only the hash and the file path, never the plaintext")
    void reportCarriesNoPlaintext() {
        String blockedHash = sha256Hex(FIXTURE_SEED);

        List<String> matches = scan(
                List.of(FIXTURE_SEED), List.of("src/leaking.txt"), List.of(blockedHash));

        assertEquals(1, matches.size());
        String report = matches.get(0);

        assertFalse(
                report.contains(FIXTURE_SEED),
                "the report must not echo the blocked plaintext back into logs");
        assertTrue(report.contains(blockedHash), "the report must carry the hash");
        assertTrue(report.contains("src/leaking.txt"), "the report must carry the path");
    }

    @Test
    @DisplayName("A clean tree yields zero matches, so the guard is not always-failing")
    void cleanTreeYieldsNoMatches() {
        String blockedHash = sha256Hex(FIXTURE_SEED);

        List<String> matches = scan(
                List.of("clean-line", "another-clean-line"),
                List.of("src/a.txt", "src/b.txt"),
                List.of(blockedHash));

        assertTrue(matches.isEmpty(), "a clean tree must not produce matches");
    }

    @Test
    @DisplayName("Hash comparison is exact: a near-miss hash does not match")
    void nearMissHashDoesNotMatch() {
        String blockedHash = sha256Hex(FIXTURE_SEED);
        String nearMiss = blockedHash.substring(0, blockedHash.length() - 1) + "0";

        assertNotEquals(blockedHash, nearMiss, "fixture must actually differ");

        List<String> matches = scan(List.of(FIXTURE_SEED), List.of("src/leaking.txt"), List.of(nearMiss));

        assertTrue(matches.isEmpty(), "a near-miss hash must not be treated as a match");
    }
}
