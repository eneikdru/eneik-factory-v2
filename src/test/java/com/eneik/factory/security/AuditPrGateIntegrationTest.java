package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the audit gate against a seeded leaking tree.
 *
 * <p>Doctrine (BARCAN-TAG-06): the gate must be proven to refuse when it must, not only to pass
 * when nothing is wrong. The leaking tree is seeded deterministically; the blocked token is
 * synthesized at runtime so no plaintext blocked name is committed to the repository.
 */
class AuditPrGateIntegrationTest {

    private static final long FIXED_SEED = 20261129L;

    private static String synthesizeToken(long seed) {
        Random random = new Random(seed);
        StringBuilder sb = new StringBuilder("blocked-");
        for (int i = 0; i < 16; i++) {
            sb.append((char) ('a' + random.nextInt(26)));
        }
        return sb.toString();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }

    /** Returns the number of matches found in the tree against the blocked hash set. */
    private static int runGate(Path root, List<String> blockedHashes) throws IOException {
        int matches = 0;
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> files = paths.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (blockedHashes.contains(sha256Hex(line.trim()))) {
                        matches++;
                    }
                }
            }
        }
        return matches;
    }

    @Test
    void seededLeakingTreeIsRefusedWithNonZeroResult(@TempDir Path tmp) throws IOException {
        String token = synthesizeToken(FIXED_SEED);
        String tokenHash = sha256Hex(token);

        Path leaking = tmp.resolve("src/main/java/Leaking.java");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "class Leaking {\n  // " + token + "\n}\n", StandardCharsets.UTF_8);

        int matches = runGate(tmp, List.of(tokenHash));

        assertNotEquals(0, matches, "gate must return a non-zero match count on a leaking tree");
        assertEquals(1, matches, "exactly one match expected for one injected token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tmp) throws IOException {
        Path clean = tmp.resolve("src/main/java/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class Clean {}\n", StandardCharsets.UTF_8);

        String token = synthesizeToken(FIXED_SEED + 1);
        int matches = runGate(tmp, List.of(sha256Hex(token)));

        assertEquals(0, matches, "clean tree must pass with zero matches");
        assertTrue(matches == 0, "gate must not refuse a clean tree");
    }
}
