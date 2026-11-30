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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They try to
 * prove it FAILS when it must: a blocked hash token injected into a fixture must
 * produce a non-zero result, and the emitted report must name only the hash and the
 * file path, never the plaintext blocked name.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_PLAINTEXT = "ZephyrineQuarantineToken";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroResult() throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blockedHashes = writeBlockedHashes(blockedHash);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(
                tree.resolve("leaking.txt"),
                "harmless prefix " + BLOCKED_PLAINTEXT + " harmless suffix\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, blockedHashes);

        assertNotEquals(0, run.exitCode, "guard must fail when a blocked token is present");
        assertTrue(run.matches >= 1, "guard must report at least one match");
    }

    @Test
    void reportNamesOnlyHashAndFilePath() throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blockedHashes = writeBlockedHashes(blockedHash);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leaking = tree.resolve("leaking.txt");
        Files.writeString(leaking, BLOCKED_PLAINTEXT + "\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, blockedHashes);

        assertNotEquals(0, run.exitCode);
        assertTrue(run.report.contains(blockedHash), "report must name the offending hash");
        assertTrue(run.report.contains("leaking.txt"), "report must name the offending file path");
        assertFalse(
                run.report.contains(BLOCKED_PLAINTEXT),
                "report must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreeWithNoBlockedTokenPasses() throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blockedHashes = writeBlockedHashes(blockedHash);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, blockedHashes);

        assertEquals(0, run.exitCode, "guard must pass on a tree with no blocked token");
        assertEquals(0, run.matches, "guard must report zero matches on a clean tree");
    }

    @Test
    void malformedBlockedHashesFileIsRejectedNotSilentlyIgnored() throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{ this is not valid json", StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "clean\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, blockedHashes);

        assertNotEquals(
                0,
                run.exitCode,
                "a malformed blocked-hash catalogue must fail closed, never pass silently");
    }

    private Path writeBlockedHashes(String... hashes) throws IOException {
        Path file = tempDir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < hashes.length; i++) {
            json.append("    \"").append(hashes[i]).append("\"");
            if (i < hashes.length - 1) {
                json.append(',');
            }
            json.append('\n');
        }
        json.append("  ]\n}\n");
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private GuardRun runGuard(Path tree, Path blockedHashes) throws Exception {
        Path script = locateGuardScript();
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

        int matches = 0;
        for (String line : output.split("\\R")) {
            if (line.contains("match") || line.contains("MATCH")) {
                matches++;
            }
        }
        return new GuardRun(exitCode, output, matches);
    }

    private Path locateGuardScript() throws IOException {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        try (Stream<Path> walk = Files.walk(Path.of("."), 4)) {
            return walk.filter(p -> p.getFileName().toString().equals("entity_leak_guard.py"))
                    .findFirst()
                    .orElseThrow(() -> new IOException("entity_leak_guard.py not found"))
                    .toAbsolutePath();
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

    private record GuardRun(int exitCode, String report, int matches) {}
}
