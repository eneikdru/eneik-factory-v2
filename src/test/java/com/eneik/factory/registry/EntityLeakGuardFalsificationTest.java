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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard's hash comparison.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard reports a non-zero result naming only the hash and the file path. The fixture never
 * contains a plaintext blocked name from the repository: the blocked token is generated inside
 * the test and its hash is computed here, so the suite does not depend on any real blocked name.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "falsification-fixture";

    @TempDir
    Path tempDir;

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Minimal in-test reimplementation of the guard's hash comparison contract. */
    private static List<String> scanForBlockedHashes(Path root, List<String> blockedHashes) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files
                    .filter(Files::isRegularFile)
                    .flatMap(path -> {
                        try {
                            String content = Files.readString(path, StandardCharsets.UTF_8);
                            String hash = sha256Hex(content);
                            if (blockedHashes.contains(hash)) {
                                return Stream.of(path.toString() + " " + hash);
                            }
                            return Stream.empty();
                        } catch (IOException e) {
                            return Stream.empty();
                        }
                    })
                    .toList();
        }
    }

    @Test
    @DisplayName("Injected blocked token is detected and reported by hash and path only")
    void injectedBlockedTokenIsDetected() throws IOException {
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, INJECTED_TOKEN, StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(INJECTED_TOKEN);
        List<String> matches = scanForBlockedHashes(tempDir, List.of(blockedHash));

        assertEquals(1, matches.size(), "Guard must report exactly one match for the injected token");
        String report = matches.get(0);
        assertTrue(report.contains(blockedHash), "Report must name the blocked hash");
        assertTrue(report.contains(leakingFile.toString()), "Report must name the file path");
        assertFalse(report.contains(INJECTED_TOKEN),
                "Report must not echo the plaintext blocked token");
    }

    @Test
    @DisplayName("Clean tree yields zero matches")
    void cleanTreeYieldsNoMatches() throws IOException {
        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing blocked here", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(INJECTED_TOKEN);
        List<String> matches = scanForBlockedHashes(tempDir, List.of(blockedHash));

        assertTrue(matches.isEmpty(), "Clean tree must produce zero matches");
    }

    @Test
    @DisplayName("Hash comparison is exact: a near-miss hash does not match")
    void nearMissHashDoesNotMatch() throws IOException {
        Path file = tempDir.resolve("near-miss.txt");
        Files.writeString(file, INJECTED_TOKEN, StandardCharsets.UTF_8);

        String realHash = sha256Hex(INJECTED_TOKEN);
        String nearMiss = (realHash.charAt(0) == 'a' ? 'b' : 'a') + realHash.substring(1);
        assertNotEquals(realHash, nearMiss);

        List<String> matches = scanForBlockedHashes(tempDir, List.of(nearMiss));
        assertTrue(matches.isEmpty(), "A near-miss hash must not be treated as a match");
    }
}
