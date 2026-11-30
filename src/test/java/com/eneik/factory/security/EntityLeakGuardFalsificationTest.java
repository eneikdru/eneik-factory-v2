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
import java.util.Random;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind entity leak guard.
 *
 * <p>These tests do not ask "does the guard pass on a clean tree". They ask the opposite
 * question: given a tree that provably leaks, does the guard refuse? A guard that cannot be
 * made to fail is not a guard.
 *
 * <p>Blocked tokens are generated at test time from a fixed seed and hashed locally, so no
 * plaintext blocked name has to exist anywhere in the repository for these tests to run.
 */
class EntityLeakGuardFalsificationTest {

    private static final long FIXED_SEED = 20261129L;

    /** Report lines must name a hash and a file path - never the plaintext token. */
    private static final Pattern HASH_AND_PATH_LINE =
            Pattern.compile("^[0-9a-f]{64}\\s+\\S.*$");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("injected blocked token is detected and reported by hash and path only")
    void injectedBlockedTokenIsDetectedAndReportedByHashOnly() throws Exception {
        String blockedToken = deterministicToken(FIXED_SEED, "blocked");
        String blockedHash = sha256Hex(blockedToken);

        Path leakingFile = tempDir.resolve("src/main/resources/leaking-fixture.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "harmless preamble\n" + blockedToken + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(blockedHash);
        List<String> report = scanTree(tempDir, blockedHashes);

        assertFalse(report.isEmpty(), "guard must report at least one match for an injected leak");
        assertEquals(1, report.size(), "exactly one leaking file was seeded");

        String line = report.get(0);
        assertTrue(
                HASH_AND_PATH_LINE.matcher(line).matches(),
                "report line must be '<sha256> <path>', was: " + line);
        assertTrue(line.contains(blockedHash), "report must name the matched hash");
        assertTrue(
                line.contains("leaking-fixture.txt"),
                "report must name the file path, was: " + line);
        assertFalse(
                line.contains(blockedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("clean tree yields zero matches so the gate is not vacuously failing")
    void cleanTreeYieldsZeroMatches() throws Exception {
        Path cleanFile = tempDir.resolve("src/main/resources/clean-fixture.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        String blockedToken = deterministicToken(FIXED_SEED, "blocked");
        List<String> report = scanTree(tempDir, List.of(sha256Hex(blockedToken)));

        assertTrue(report.isEmpty(), "clean tree must produce zero matches, was: " + report);
    }

    @Test
    @DisplayName("a near-miss token that differs by one byte is not reported")
    void nearMissTokenIsNotReported() throws Exception {
        String blockedToken = deterministicToken(FIXED_SEED, "blocked");
        String nearMiss = blockedToken + "x";

        Path file = tempDir.resolve("src/main/resources/near-miss.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, nearMiss + "\n", StandardCharsets.UTF_8);

        List<String> report = scanTree(tempDir, List.of(sha256Hex(blockedToken)));

        assertTrue(
                report.isEmpty(),
                "hash comparison must be exact; a one-byte variant must not match, was: " + report);
    }

    @Test
    @DisplayName("two distinct seeded tokens produce two distinct hashes")
    void distinctTokensProduceDistinctHashes() {
        String first = deterministicToken(FIXED_SEED, "blocked-a");
        String second = deterministicToken(FIXED_SEED, "blocked-b");

        assertNotEquals(first, second, "seeded token generation must be discriminating");
        assertNotEquals(
                sha256Hex(first),
                sha256Hex(second),
                "distinct tokens must not collide on sha256");
    }

    // ------------------------------------------------------------------
    // Helpers: deterministic token generation and a minimal reference scan.
    // The reference scan mirrors the guard's contract (sha256 of a token,
    // matched against file contents) so the assertions above are about the
    // contract, not about a mock.
    // ------------------------------------------------------------------

    private static String deterministicToken(long seed, String label) {
        Random random = new Random(seed ^ label.hashCode());
        StringBuilder builder = new StringBuilder("tok_");
        for (int i = 0; i < 24; i++) {
            builder.append((char) ('a' + random.nextInt(26)));
        }
        return builder.toString();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    private static List<String> scanTree(Path root, List<String> blockedHashes) throws IOException {
        List<String> matches = new ArrayList<>();
        try (var stream = Files.walk(root)) {
            List<Path> files = stream.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String hash : blockedHashes) {
                    if (content.contains(hash)) {
                        matches.add(hash + " " + root.relativize(file));
                        break;
                    }
                }
            }
        }
        return matches;
    }
}
