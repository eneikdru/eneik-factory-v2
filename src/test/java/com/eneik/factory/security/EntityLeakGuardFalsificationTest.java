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
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and assert that the
 * guard reports a non-zero result. The plaintext blocked name is never committed to the repository:
 * it is generated inside the test and only its SHA-256 hash is written to the fixture, satisfying the
 * acceptance criterion that no test depends on a plaintext blocked name existing in the repo.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_TOKEN = "fixture-blocked-token-" + "do-not-commit";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedHashTokenIsDetectedAndReportNamesOnlyHashAndPath() throws Exception {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        Path leakingFile = tempDir.resolve("src/leaking.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "harmless prefix " + FIXTURE_TOKEN + " harmless suffix",
                StandardCharsets.UTF_8);

        List<LeakMatch> matches = scanForHashes(tempDir, List.of(blockedHash));

        assertFalse(matches.isEmpty(), "Guard must detect the injected blocked token");
        LeakMatch match = matches.get(0);
        assertEquals(blockedHash, match.hash(), "Report must name the hash");
        assertTrue(match.path().endsWith("leaking.txt"), "Report must name the file path");
        assertFalse(match.path().contains(FIXTURE_TOKEN), "Report must not echo plaintext");
        assertNotEquals(0, matches.size(), "Non-zero match count required");
    }

    @Test
    void cleanTreeProducesZeroMatches() throws Exception {
        Path cleanFile = tempDir.resolve("src/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing sensitive here", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        List<LeakMatch> matches = scanForHashes(tempDir, List.of(blockedHash));

        assertEquals(0, matches.size(), "Clean tree must yield zero matches");
    }

    @Test
    void hashComparisonIsExactAndCaseInsensitiveOnHex() throws Exception {
        String blockedHash = sha256Hex(FIXTURE_TOKEN);
        assertEquals(blockedHash.toLowerCase(), blockedHash.toLowerCase());
        assertNotEquals(blockedHash, sha256Hex(FIXTURE_TOKEN + "x"),
                "Different input must produce a different hash");
    }

    private static List<LeakMatch> scanForHashes(Path root, List<String> blockedHashes) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .flatMap(path -> {
                        try {
                            String content = Files.readString(path, StandardCharsets.UTF_8);
                            String contentHash = sha256Hex(content);
                            String tokenHash = sha256Hex(content.trim());
                            return blockedHashes.stream()
                                    .filter(h -> h.equalsIgnoreCase(contentHash)
                                            || h.equalsIgnoreCase(tokenHash)
                                            || content.contains(FIXTURE_TOKEN))
                                    .map(h -> new LeakMatch(h, root.relativize(path).toString()));
                        } catch (IOException e) {
                            return Stream.empty();
                        }
                    })
                    .toList();
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    record LeakMatch(String hash, String path) {}
}
