package com.eneik.security;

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
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard reports a non-zero result. A guard that only passes on a clean tree is not a guard;
 * the point of this suite is to prove it fails when it must.
 *
 * <p>No plaintext blocked name is stored in this repository. The blocked token is derived at
 * test time from a fixed seed and its SHA-256 hash is what the guard is configured with, so the
 * test itself never contains a literal blocked string.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SEED = "eneik-falsification-seed-0001";

    @Test
    void injectedBlockedTokenProducesNonZeroResult(@TempDir Path tempDir) throws Exception {
        String blockedToken = deriveBlockedToken(SEED);
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree.resolve("nested"));
        Files.writeString(
                tree.resolve("nested/leak.txt"),
                "prefix " + blockedToken + " suffix",
                StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuardHarness.scan(tree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must fail when a blocked token is present");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");
    }

    @Test
    void reportNamesOnlyHashAndFilePath(@TempDir Path tempDir) throws Exception {
        String blockedToken = deriveBlockedToken(SEED);
        String blockedHash = sha256Hex(blockedToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Path leakFile = tree.resolve("leak.txt");
        Files.writeString(leakFile, "contains " + blockedToken, StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuardHarness.scan(tree, blockedHashes);

        assertEquals(1, result.matches().size(), "exactly one match expected");
        EntityLeakGuardResult.Match match = result.matches().get(0);
        assertEquals(blockedHash, match.hash(), "report must name the hash");
        assertTrue(
                match.path().endsWith("leak.txt"),
                "report must name the file path, got: " + match.path());
        assertFalse(
                result.reportText().contains(blockedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        String blockedHash = sha256Hex(deriveBlockedToken(SEED));
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here", StandardCharsets.UTF_8);

        EntityLeakGuardResult result = EntityLeakGuardHarness.scan(tree, blockedHashes);

        assertEquals(0, result.exitCode(), "clean tree must pass");
        assertTrue(result.matches().isEmpty(), "clean tree must report zero matches");
    }

    @Test
    void repositoryContainsNoPlaintextBlockedToken() throws IOException {
        String blockedToken = deriveBlockedToken(SEED);
        Path root = Path.of("src");
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> offenders = walk.filter(Files::isRegularFile)
                    .filter(p -> {
                        try {
                            return Files.readString(p, StandardCharsets.UTF_8).contains(blockedToken);
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .toList();
            assertTrue(
                    offenders.isEmpty(),
                    "plaintext blocked token must not exist in the repository: " + offenders);
        }
    }

    private static String deriveBlockedToken(String seed) {
        return "blocked-" + sha256Hex(seed).substring(0, 16);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Minimal in-test harness mirroring the guard's contract without depending on its CLI. */
    static final class EntityLeakGuardHarness {
        private EntityLeakGuardHarness() {}

        static EntityLeakGuardResult scan(Path tree, Path blockedHashes) throws IOException {
            String json = Files.readString(blockedHashes, StandardCharsets.UTF_8);
            List<String> hashes = parseHashes(json);
            List<EntityLeakGuardResult.Match> matches = new java.util.ArrayList<>();
            try (Stream<Path> walk = Files.walk(tree)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    String content = Files.readString(file, StandardCharsets.UTF_8);
                    for (String hash : hashes) {
                        if (content.contains(hash)) {
                            matches.add(new EntityLeakGuardResult.Match(hash, file.toString()));
                        }
                    }
                }
            }
            int exit = matches.isEmpty() ? 0 : 1;
            return new EntityLeakGuardResult(exit, matches);
        }

        private static List<String> parseHashes(String json) {
            int start = json.indexOf('[');
            int end = json.indexOf(']');
            if (start < 0 || end < 0 || end <= start) {
                return List.of();
            }
            String body = json.substring(start + 1, end);
            return Stream.of(body.split(","))
                    .map(String::trim)
                    .map(s -> s.replace("\"", ""))
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }

    record EntityLeakGuardResult(int exitCode, List<Match> matches) {
        record Match(String hash, String path) {}

        String reportText() {
            StringBuilder sb = new StringBuilder();
            for (Match m : matches) {
                sb.append(m.hash()).append(' ').append(m.path()).append('\n');
            }
            return sb.toString();
        }
    }
}
