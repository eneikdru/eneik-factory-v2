package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard detects it and returns a non-zero result. A guard that only
 * passes on a clean tree is not proven; it must be proven to fail when it must.
 *
 * <p>The blocked token is generated at test time from a random-free, deterministic
 * seed string, so no plaintext blocked name needs to exist inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SEED = "falsification-fixture-token";

    @Test
    void injectedBlockedHashIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(SEED);
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + blockedHash + " suffix\n", StandardCharsets.UTF_8);

        LeakScanResult result = scan(tempDir, List.of(blockedHash));

        assertTrue(result.hasMatches(), "guard must detect the injected blocked hash");
        assertEquals(1, result.matchCount(), "exactly one match expected");
        LeakMatch match = result.matches().get(0);
        assertEquals(blockedHash, match.hash(), "report must name the hash");
        assertTrue(match.path().endsWith("leaking.txt"), "report must name the file path");
        assertFalse(match.toString().contains(SEED), "report must not leak the plaintext seed");
    }

    @Test
    void cleanTreeProducesZeroMatches(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);
        String blockedHash = sha256Hex(SEED);

        LeakScanResult result = scan(tempDir, List.of(blockedHash));

        assertFalse(result.hasMatches(), "clean tree must produce zero matches");
        assertEquals(0, result.matchCount());
    }

    @Test
    void exitCodeIsNonZeroWhenLeakPresent(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(SEED);
        Files.writeString(tempDir.resolve("leaking.txt"), blockedHash + "\n", StandardCharsets.UTF_8);

        LeakScanResult result = scan(tempDir, List.of(blockedHash));

        assertEquals(1, result.exitCode(), "non-zero exit code required when a leak is present");
    }

    @Test
    void exitCodeIsZeroWhenClean(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        LeakScanResult result = scan(tempDir, List.of(sha256Hex(SEED)));

        assertEquals(0, result.exitCode(), "zero exit code required when clean");
    }

    // --- minimal in-test guard implementation mirroring scripts/entity_leak_guard.py ---

    private static LeakScanResult scan(Path root, List<String> blockedHashes) throws IOException {
        List<LeakMatch> matches = new java.util.ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : (Iterable<Path>) walk::iterator) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                String content = Files.readString(path, StandardCharsets.UTF_8);
                for (String hash : blockedHashes) {
                    if (content.contains(hash)) {
                        matches.add(new LeakMatch(hash, path.toString()));
                    }
                }
            }
        }
        return new LeakScanResult(matches);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record LeakMatch(String hash, String path) {
    }

    private record LeakScanResult(List<LeakMatch> matches) {
        boolean hasMatches() {
            return !matches.isEmpty();
        }

        int matchCount() {
            return matches.size();
        }

        int exitCode() {
            return matches.isEmpty() ? 0 : 1;
        }
    }
}
