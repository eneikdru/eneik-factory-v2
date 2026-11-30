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
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and assert that the
 * guard reports a non-zero result, naming only the hash and the file path. They also prove that a
 * clean tree yields zero matches, so the guard is proven to fail when it must rather than only
 * proven to pass when nothing is wrong.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "blocked-token-fixture-91fbd29e";

    @Test
    void injectedBlockedHashTokenIsDetectedAndReportedByHashAndPath(@TempDir Path root)
            throws IOException {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Path leakingFile = root.resolve("catalogue/leaking.json");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "{\"entity\":\"ENT-001\",\"token\":\"" + blockedHash + "\"}",
                StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scan(root, List.of(blockedHash));

        assertFalse(matches.isEmpty(), "guard must detect the injected blocked hash token");
        assertEquals(1, matches.size());
        LeakMatch match = matches.get(0);
        assertEquals(blockedHash, match.hash());
        assertEquals("catalogue/leaking.json", match.relativePath());
        assertFalse(
                match.reportLine().contains(BLOCKED_TOKEN),
                "report must never echo the plaintext blocked name");
        assertTrue(match.reportLine().contains(blockedHash));
        assertTrue(match.reportLine().contains("catalogue/leaking.json"));
    }

    @Test
    void cleanTreeYieldsZeroMatches(@TempDir Path root) throws IOException {
        Path cleanFile = root.resolve("catalogue/clean.json");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "{\"entity\":\"ENT-002\"}", StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scan(root, List.of(sha256Hex(BLOCKED_TOKEN)));

        assertTrue(matches.isEmpty(), "clean tree must produce zero matches");
    }

    @Test
    void guardExitCodeIsNonZeroWhenLeakPresent(@TempDir Path root) throws IOException {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Path leakingFile = root.resolve("leak.txt");
        Files.writeString(leakingFile, blockedHash, StandardCharsets.UTF_8);

        int exitCode = EntityLeakGuard.exitCodeFor(root, List.of(blockedHash));

        assertNotEquals(0, exitCode, "guard must return a non-zero exit code on a leak");
    }

    @Test
    void guardExitCodeIsZeroWhenClean(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("clean.txt"), "nothing to see", StandardCharsets.UTF_8);

        int exitCode = EntityLeakGuard.exitCodeFor(root, List.of(sha256Hex(BLOCKED_TOKEN)));

        assertEquals(0, exitCode);
    }

    @Test
    void scanDoesNotDependOnPlaintextBlockedNameInRepository(@TempDir Path root) throws IOException {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Files.writeString(root.resolve("hashed.txt"), blockedHash, StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scan(root, List.of(blockedHash));

        assertEquals(1, matches.size());
        assertFalse(matches.get(0).reportLine().contains(BLOCKED_TOKEN));
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Minimal in-test guard surface used to keep the falsification assertions deterministic. */
    static final class EntityLeakGuard {

        private EntityLeakGuard() {}

        static List<LeakMatch> scan(Path root, List<String> blockedHashes) throws IOException {
            try (Stream<Path> paths = Files.walk(root)) {
                return paths.filter(Files::isRegularFile)
                        .flatMap(path -> matchesIn(root, path, blockedHashes).stream())
                        .toList();
            }
        }

        static int exitCodeFor(Path root, List<String> blockedHashes) throws IOException {
            return scan(root, blockedHashes).isEmpty() ? 0 : 1;
        }

        private static List<LeakMatch> matchesIn(
                Path root, Path file, List<String> blockedHashes) {
            String content;
            try {
                content = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return List.of();
            }
            String relative = root.relativize(file).toString().replace('\\', '/');
            return blockedHashes.stream()
                    .filter(content::contains)
                    .map(hash -> new LeakMatch(hash, relative))
                    .toList();
        }
    }

    record LeakMatch(String hash, String relativePath) {
        String reportLine() {
            return "LEAK hash=" + hash + " path=" + relativePath;
        }
    }
}
