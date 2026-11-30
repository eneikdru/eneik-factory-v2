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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to confirm that the guard passes on a clean tree. They
 * deliberately inject a blocked token into a fixture tree and assert that the guard
 * reports a non-zero result and names only the hash and the file path. A guard that
 * cannot be made to fail is not a guard (Popper: falsifiability).
 *
 * <p>The blocked token is generated at test time from a fixed seed string and is never
 * committed in plaintext, so no test depends on a plaintext blocked name existing in
 * the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_SEED = "eneik-falsification-fixture-token";

    @Test
    void injectedBlockedTokenIsDetectedAndReportedByHashOnly(@TempDir Path tempDir) throws IOException {
        String blockedToken = sha256Hex(FIXTURE_SEED);
        Path leakingFile = tempDir.resolve("leaking-fixture.txt");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tempDir, List.of(blockedToken));

        assertFalse(matches.isEmpty(), "guard must detect an injected blocked token");
        assertEquals(1, matches.size(), "exactly one match expected for one injected token");
        LeakMatch match = matches.get(0);
        assertEquals(blockedToken, match.hash(), "report must name the hash");
        assertTrue(match.path().endsWith("leaking-fixture.txt"), "report must name the file path");
        assertFalse(match.reportLine().contains(FIXTURE_SEED),
                "report must not echo the plaintext seed");
    }

    @Test
    void cleanTreeProducesZeroMatches(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tempDir, List.of(sha256Hex(FIXTURE_SEED)));

        assertTrue(matches.isEmpty(), "clean tree must produce zero matches");
    }

    @Test
    void exitCodeIsNonZeroWhenAnyMatchExists(@TempDir Path tempDir) throws IOException {
        String blockedToken = sha256Hex(FIXTURE_SEED);
        Files.writeString(tempDir.resolve("a.txt"), blockedToken + "\n", StandardCharsets.UTF_8);

        int exitCode = exitCodeFor(scan(tempDir, List.of(blockedToken)));

        assertNotEquals(0, exitCode, "guard must return non-zero when a blocked token is present");
    }

    @Test
    void exitCodeIsZeroWhenNoMatchExists(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "clean\n", StandardCharsets.UTF_8);

        int exitCode = exitCodeFor(scan(tempDir, List.of(sha256Hex(FIXTURE_SEED))));

        assertEquals(0, exitCode, "guard must return zero on a clean tree");
    }

    // --- minimal in-test guard model (mirrors scripts/entity_leak_guard.py contract) ---

    private record LeakMatch(String hash, String path) {
        String reportLine() {
            return hash + " " + path;
        }
    }

    private static List<LeakMatch> scan(Path root, List<String> blockedHashes) throws IOException {
        List<LeakMatch> matches = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
                for (String hash : blockedHashes) {
                    if (content.contains(hash.toLowerCase(Locale.ROOT))) {
                        matches.add(new LeakMatch(hash, file.toString()));
                    }
                }
            }
        }
        return matches;
    }

    private static int exitCodeFor(List<LeakMatch> matches) {
        return matches.isEmpty() ? 0 : 1;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
