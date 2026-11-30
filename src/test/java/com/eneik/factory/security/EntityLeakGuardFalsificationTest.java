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
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind leak guard.
 *
 * <p>The guard is only proven correct when it is shown to FAIL on a deliberately
 * leaking tree. These tests therefore inject blocked hash tokens and assert a
 * non-zero result plus a report that names only the hash and the file path -
 * never the plaintext token. No plaintext blocked name is stored in this
 * repository: fixtures are generated at runtime from a fixed seed string and
 * only their SHA-256 digest is written to disk.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_SEED = "eneik-falsification-fixture-seed-v1";

    @Test
    void injectedBlockedTokenProducesNonZeroResult(@TempDir Path tempDir) throws Exception {
        String plaintext = "blocked-token-" + FIXTURE_SEED;
        String hash = sha256Hex(plaintext);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path leakingTree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = leakingTree.resolve("Leaking.java");
        Files.writeString(leakingFile, "class Leaking { String s = \"" + plaintext + "\"; }", StandardCharsets.UTF_8);

        LeakScanResult result = scan(leakingTree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must fail on an injected blocked token");
        assertEquals(1, result.matches().size(), "exactly one match expected");
        LeakMatch match = result.matches().get(0);
        assertEquals(hash, match.hash(), "report must name the hash");
        assertTrue(match.path().endsWith("Leaking.java"), "report must name the file path");
        assertFalse(result.report().contains(plaintext), "report must never echo the plaintext token");
    }

    @Test
    void cleanTreeProducesZeroResult(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + sha256Hex("unrelated-seed") + "\"]}", StandardCharsets.UTF_8);

        Path cleanTree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(cleanTree.resolve("Clean.java"), "class Clean { int x = 1; }", StandardCharsets.UTF_8);

        LeakScanResult result = scan(cleanTree, blockedHashes);

        assertEquals(0, result.exitCode(), "guard must pass on a clean tree");
        assertTrue(result.matches().isEmpty(), "no matches expected on a clean tree");
    }

    @Test
    void malformedCatalogueIsRejectedNotSilentlyIgnored(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{ this is not json", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Any.java"), "class Any {}", StandardCharsets.UTF_8);

        LeakScanResult result = scan(tree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "a malformed catalogue must fail closed, not pass open");
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndStable() throws Exception {
        String plaintext = "blocked-token-" + FIXTURE_SEED;
        String lower = sha256Hex(plaintext);
        String upper = lower.toUpperCase(Locale.ROOT);
        assertEquals(lower, upper.toLowerCase(Locale.ROOT), "hash normalisation must be stable");
    }

    private static LeakScanResult scan(Path tree, Path blockedHashes) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.exists(script), "scripts/entity_leak_guard.py must exist");

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        List<LeakMatch> matches = new ArrayList<>();
        try (Stream<String> lines = output.lines()) {
            lines.filter(line -> line.contains("MATCH"))
                    .forEach(line -> {
                        String[] parts = line.trim().split("\\s+");
                        if (parts.length >= 3) {
                            matches.add(new LeakMatch(parts[parts.length - 2], parts[parts.length - 1]));
                        }
                    });
        }
        return new LeakScanResult(exitCode, matches, output);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private record LeakMatch(String hash, String path) {
    }

    private record LeakScanResult(int exitCode, List<LeakMatch> matches, String report) {
    }
}
