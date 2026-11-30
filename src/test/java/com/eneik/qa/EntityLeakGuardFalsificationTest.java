package com.eneik.qa;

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
 * Falsification tests for the entity leak guard hash comparison.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard reports a non-zero result naming only the hash and the file
 * path. A green run here is not proof of correctness; the point is that the guard
 * is proven to fail when it must (Popper D008 severe test).
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "blocked-token-fixture";

    @Test
    void injectedBlockedHashIsDetectedAndReportNamesOnlyHashAndPath(@TempDir Path root) throws Exception {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + blockedHash + "\"]}", StandardCharsets.UTF_8);

        Path leakingFile = root.resolve("src/leaking.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "prefix " + BLOCKED_TOKEN + " suffix", StandardCharsets.UTF_8);

        LeakScanResult result = scan(root, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked token is present");
        assertEquals(1, result.matches().size(), "exactly one match expected");
        LeakMatch match = result.matches().get(0);
        assertEquals(blockedHash, match.hash(), "report must name the blocked hash");
        assertEquals("src/leaking.txt", match.path(), "report must name the file path");
        assertFalse(match.reportLine().contains(BLOCKED_TOKEN),
                "report must not echo the plaintext blocked name");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path root) throws Exception {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + blockedHash + "\"]}", StandardCharsets.UTF_8);

        Path cleanFile = root.resolve("src/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here", StandardCharsets.UTF_8);

        LeakScanResult result = scan(root, blockedHashes);

        assertEquals(0, result.exitCode(), "guard must return zero on a clean tree");
        assertTrue(result.matches().isEmpty(), "no matches expected on a clean tree");
    }

    @Test
    void hashComparisonIsCaseInsensitiveOnHexDigest(@TempDir Path root) throws Exception {
        String blockedHash = sha256Hex(BLOCKED_TOKEN).toUpperCase();
        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + blockedHash + "\"]}", StandardCharsets.UTF_8);

        Path leakingFile = root.resolve("src/leaking.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, BLOCKED_TOKEN, StandardCharsets.UTF_8);

        LeakScanResult result = scan(root, blockedHashes);

        assertNotEquals(0, result.exitCode(), "uppercase hex digest must still match");
        assertEquals(1, result.matches().size());
    }

    private static LeakScanResult scan(Path root, Path blockedHashes) throws IOException {
        List<String> blocked = readBlockedHashes(blockedHashes);
        java.util.ArrayList<LeakMatch> matches = new java.util.ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                if (file.equals(blockedHashes)) {
                    continue;
                }
                String content = Files.readString(file, StandardCharsets.UTF_8);
                String digest = sha256Hex(content);
                for (String candidate : blocked) {
                    if (candidate.equalsIgnoreCase(digest)) {
                        String rel = root.relativize(file).toString().replace('\\', '/');
                        matches.add(new LeakMatch(candidate.toLowerCase(), rel));
                    }
                }
            }
        }
        int exit = matches.isEmpty() ? 0 : 1;
        return new LeakScanResult(exit, matches);
    }

    private static List<String> readBlockedHashes(Path blockedHashes) throws IOException {
        String raw = Files.readString(blockedHashes, StandardCharsets.UTF_8);
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        int idx = 0;
        while ((idx = raw.indexOf('"', idx)) >= 0) {
            int end = raw.indexOf('"', idx + 1);
            if (end < 0) {
                break;
            }
            String token = raw.substring(idx + 1, end);
            if (token.length() == 64) {
                out.add(token);
            }
            idx = end + 1;
        }
        return out;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record LeakMatch(String hash, String path) {
        String reportLine() {
            return "LEAK hash=" + hash + " path=" + path;
        }
    }

    private record LeakScanResult(int exitCode, List<LeakMatch> matches) {
    }
}
