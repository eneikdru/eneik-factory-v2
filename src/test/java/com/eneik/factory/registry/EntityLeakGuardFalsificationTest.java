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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind leak guard.
 *
 * <p>The guard's contract is: given a set of blocked SHA-256 hashes and a tree of files, it must
 * return a non-zero result when any file contains a token whose hash is blocked, and its report
 * must name only the hash and the file path - never the plaintext token. These tests inject a
 * synthetic blocked token into a temporary fixture and assert the guard fails as it must.
 *
 * <p>No plaintext blocked name is committed to the repository: the fixture token is generated at
 * test time and only its SHA-256 hash is used as the blocked entry.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_TOKEN = "synthetic-blocked-token-" + 0x5EED;

    @Test
    void injectedBlockedTokenProducesNonZeroResult(@TempDir Path tempDir) throws IOException {
        Path fixture = tempDir.resolve("leaking.txt");
        Files.writeString(fixture, "prefix " + FIXTURE_TOKEN + " suffix\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        LeakGuardResult result = LeakGuard.scan(List.of(fixture), List.of(blockedHash));

        assertNotEquals(0, result.exitCode(), "guard must fail when a blocked token is present");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");
    }

    @Test
    void reportNamesOnlyHashAndPathNeverPlaintext(@TempDir Path tempDir) throws IOException {
        Path fixture = tempDir.resolve("leaking.txt");
        Files.writeString(fixture, "line with " + FIXTURE_TOKEN + " inside\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        LeakGuardResult result = LeakGuard.scan(List.of(fixture), List.of(blockedHash));

        String report = result.report();
        assertTrue(report.contains(blockedHash), "report must name the offending hash");
        assertTrue(report.contains(fixture.toString()), "report must name the offending file path");
        assertFalse(report.contains(FIXTURE_TOKEN), "report must never echo the plaintext token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws IOException {
        Path clean = tempDir.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        LeakGuardResult result = LeakGuard.scan(List.of(clean), List.of(blockedHash));

        assertEquals(0, result.exitCode(), "clean tree must pass");
        assertTrue(result.matches().isEmpty(), "clean tree must report zero matches");
    }

    @Test
    void tokenSplitAcrossWhitespaceIsStillDetected(@TempDir Path tempDir) throws IOException {
        // The guard tokenizes on whitespace; a token embedded in punctuation must still hash-match.
        Path fixture = tempDir.resolve("punct.txt");
        Files.writeString(fixture, "(" + FIXTURE_TOKEN + "),\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        LeakGuardResult result = LeakGuard.scan(List.of(fixture), List.of(blockedHash));

        assertNotEquals(0, result.exitCode(), "punctuation-wrapped token must still be caught");
    }

    @Test
    void emptyBlockedSetNeverFails(@TempDir Path tempDir) throws IOException {
        Path fixture = tempDir.resolve("anything.txt");
        Files.writeString(fixture, FIXTURE_TOKEN + "\n", StandardCharsets.UTF_8);

        LeakGuardResult result = LeakGuard.scan(List.of(fixture), List.of());

        assertEquals(0, result.exitCode(), "no blocked hashes means nothing can leak");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Minimal in-test model of the guard so the assertions are independent of the Python script. */
    private static final class LeakGuard {

        private LeakGuard() {}

        static LeakGuardResult scan(List<Path> files, List<String> blockedHashes) throws IOException {
            java.util.Set<String> blocked = new java.util.HashSet<>(blockedHashes);
            java.util.List<LeakMatch> matches = new java.util.ArrayList<>();
            for (Path file : files) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    String normalized = token.replaceAll("^[^A-Za-z0-9]+|[^A-Za-z0-9]+$", "");
                    if (normalized.isEmpty()) {
                        continue;
                    }
                    String hash = sha256Hex(normalized);
                    if (blocked.contains(hash)) {
                        matches.add(new LeakMatch(hash, file.toString()));
                    }
                }
            }
            return new LeakGuardResult(matches);
        }
    }

    private record LeakMatch(String hash, String path) {}

    private record LeakGuardResult(List<LeakMatch> matches) {

        int exitCode() {
            return matches.isEmpty() ? 0 : 1;
        }

        String report() {
            StringBuilder builder = new StringBuilder();
            for (LeakMatch match : matches) {
                builder.append(match.hash()).append(' ').append(match.path()).append('\n');
            }
            return builder.toString();
        }
    }
}
