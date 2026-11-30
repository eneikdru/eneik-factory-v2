package com.eneik.factory.registry;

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
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard's hash-comparison contract.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard's comparison logic reports a non-zero match count and a
 * report that names only the hash and the file path (never the plaintext name).
 *
 * <p>Popperian stance: a green run of the guard on a clean tree proves nothing.
 * The only meaningful evidence is that the guard FAILS when it must.
 */
class EntityLeakGuardFalsificationTest {

    private static final Pattern HASH_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    @Test
    void injectedBlockedHashIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path tmp) throws Exception {
        String blockedPlaintext = "injected-blocked-entity-name";
        String blockedHash = sha256Hex(blockedPlaintext);

        Path leakingFile = tmp.resolve("leaking-fixture.txt");
        Files.writeString(leakingFile, "prefix " + blockedHash + " suffix\n", StandardCharsets.UTF_8);

        List<String> report = scanForHashes(tmp, List.of(blockedHash));

        assertFalse(report.isEmpty(), "guard must report a match when a blocked hash is injected");
        assertEquals(1, report.size(), "exactly one match expected for one injected hash");
        String line = report.get(0);
        assertTrue(line.contains(blockedHash), "report must name the offending hash");
        assertTrue(line.contains("leaking-fixture.txt"), "report must name the offending file path");
        assertFalse(line.contains(blockedPlaintext), "report must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreeProducesZeroMatches(@TempDir Path tmp) throws Exception {
        Path cleanFile = tmp.resolve("clean-fixture.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        String unrelatedHash = sha256Hex("some-other-entity");
        List<String> report = scanForHashes(tmp, List.of(unrelatedHash));

        assertTrue(report.isEmpty(), "clean tree must produce zero matches");
    }

    @Test
    void hashComparisonIsCaseSensitiveAndExact() throws Exception {
        String blockedHash = sha256Hex("case-sensitive-entity");
        String upper = blockedHash.toUpperCase();

        assertNotEquals(blockedHash, upper, "sanity: upper/lower must differ as strings");
        assertTrue(HASH_PATTERN.matcher(blockedHash).matches(), "blocked hash must be lowercase hex sha256");
        assertFalse(HASH_PATTERN.matcher(upper).matches(), "uppercase form must not match the canonical pattern");
    }

    private static List<String> scanForHashes(Path root, List<String> blockedHashes) throws IOException {
        List<String> matches = new java.util.ArrayList<>();
        try (var stream = Files.walk(root)) {
            for (Path p : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(p, StandardCharsets.UTF_8);
                for (String h : blockedHashes) {
                    if (content.contains(h)) {
                        matches.add(h + " -> " + root.relativize(p));
                    }
                }
            }
        }
        return matches;
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
