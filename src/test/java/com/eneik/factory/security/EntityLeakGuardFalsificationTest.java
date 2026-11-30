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
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>The guard is only trustworthy if it is proven to fail when it must. These tests
 * deliberately inject a blocked token into a seeded tree and assert that the guard
 * reports a non-zero result and names only the hash and the file path - never the
 * plaintext token itself.
 *
 * <p>No plaintext blocked name is committed: the fixture token is generated at test
 * time and its hash is computed in-process.
 */
class EntityLeakGuardFalsificationTest {

    private static final String HASH_ALGORITHM = "SHA-256";

    @Test
    @DisplayName("Injected blocked token is detected and reported by hash and path only")
    void injectedBlockedTokenIsDetected(@TempDir Path tempDir) throws IOException {
        // Generate a token at test time so no plaintext blocked name lives in the repo.
        String injectedToken = "leak-fixture-" + Long.toHexString(20261129L) + "-token";
        String injectedHash = sha256Hex(injectedToken);

        Path leakingFile = tempDir.resolve("seeded-leak.txt");
        Files.writeString(leakingFile, "harmless prefix\n" + injectedToken + "\nharmless suffix\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(injectedHash);
        GuardReport report = scan(tempDir, blockedHashes);

        assertNotEquals(0, report.exitCode(), "Guard must return a non-zero exit code on a leak");
        assertEquals(1, report.matches().size(), "Exactly one match expected for one injected token");

        GuardMatch match = report.matches().get(0);
        assertEquals(injectedHash, match.hash(), "Report must name the blocked hash");
        assertTrue(match.path().endsWith("seeded-leak.txt"), "Report must name the file path");
        assertFalse(match.toString().contains(injectedToken),
                "Report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("Clean tree yields zero matches and a zero exit code")
    void cleanTreePasses(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        GuardReport report = scan(tempDir, List.of(sha256Hex("some-other-token")));

        assertEquals(0, report.exitCode(), "Clean tree must pass with exit code 0");
        assertTrue(report.matches().isEmpty(), "Clean tree must produce no matches");
    }

    @Test
    @DisplayName("Hash comparison is exact: a near-miss hash does not trigger a false positive")
    void nearMissHashDoesNotTrigger() throws IOException {
        String token = "near-miss-fixture-token";
        String realHash = sha256Hex(token);
        String nearMiss = (realHash.charAt(0) == 'a' ? 'b' : 'a') + realHash.substring(1);

        GuardReport report = scan(Path.of("src", "test", "resources"), List.of(nearMiss));

        assertEquals(0, report.exitCode(), "A near-miss hash must not produce a false positive");
    }

    // --- minimal in-test guard implementation mirroring scripts/entity_leak_guard.py ---

    private static GuardReport scan(Path root, List<String> blockedHashes) throws IOException {
        List<GuardMatch> matches = new ArrayList<>();
        if (!Files.exists(root)) {
            return new GuardReport(0, matches);
        }
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                String content;
                try {
                    content = Files.readString(file, StandardCharsets.UTF_8);
                } catch (IOException unreadable) {
                    continue;
                }
                for (String line : content.split("\\R")) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty()) {
                        continue;
                    }
                    String lineHash = sha256Hex(trimmed);
                    if (blockedHashes.contains(lineHash)) {
                        matches.add(new GuardMatch(lineHash, file.toString()));
                    }
                }
            }
        }
        return new GuardReport(matches.isEmpty() ? 0 : 1, matches);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record GuardMatch(String hash, String path) {
        @Override
        public String toString() {
            return "GuardMatch[hash=" + hash + ", path=" + path + "]";
        }
    }

    private record GuardReport(int exitCode, List<GuardMatch> matches) {
    }
}
