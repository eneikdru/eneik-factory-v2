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
 * Falsification tests for the entity leak guard's hash comparison.
 *
 * <p>The guard is proven to fail when it must: a blocked token is injected into a
 * temporary tree, the guard is executed against it, and the test asserts a
 * non-zero exit plus a report that names only the hash and the file path. The
 * plaintext blocked name never exists inside the repository - it is generated
 * inside the test's temporary directory and discarded with it.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json";

    @TempDir
    Path tempDir;

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path cleanTree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                cleanTree.resolve("README.md"),
                "# Clean tree\n\nNo blocked tokens here.\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(cleanTree);

        assertEquals(0, run.exitCode(), "clean tree must pass the guard: " + run.output());
        assertTrue(
                run.output().contains("0 matches") || run.output().contains("0 match"),
                "clean run must report zero matches: " + run.output());
    }

    @Test
    void injectedBlockedTokenFailsWithNonZeroExit() throws Exception {
        Path leakingTree = Files.createDirectories(tempDir.resolve("leaking"));
        Path leakingFile = leakingTree.resolve("leak.txt");
        String blockedToken = "blocked-token-" + sha256Hex("entity-leak-guard-fixture");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        Path blockedHashes = writeBlockedHashes(leakingTree, blockedToken);
        GuardRun run = runGuard(leakingTree, blockedHashes);

        assertNotEquals(0, run.exitCode(), "injected blocked token must fail the guard: " + run.output());
        assertTrue(
                run.output().contains(sha256Hex(blockedToken)),
                "report must name the blocked hash: " + run.output());
        assertTrue(
                run.output().contains("leak.txt"),
                "report must name the offending file path: " + run.output());
        assertFalse(
                run.output().contains(blockedToken),
                "report must never echo the plaintext blocked token: " + run.output());
    }

    @Test
    void reportNamesOnlyHashAndPathForEveryMatch() throws Exception {
        Path leakingTree = Files.createDirectories(tempDir.resolve("multi"));
        String firstToken = "blocked-alpha-" + sha256Hex("alpha");
        String secondToken = "blocked-beta-" + sha256Hex("beta");
        Files.writeString(leakingTree.resolve("a.txt"), firstToken + "\n", StandardCharsets.UTF_8);
        Files.writeString(leakingTree.resolve("b.txt"), secondToken + "\n", StandardCharsets.UTF_8);

        Path blockedHashes = writeBlockedHashes(leakingTree, firstToken, secondToken);
        GuardRun run = runGuard(leakingTree, blockedHashes);

        assertNotEquals(0, run.exitCode(), "two injected tokens must fail the guard: " + run.output());
        List<String> lines = run.output().lines().filter(line -> line.contains("a.txt") || line.contains("b.txt")).toList();
        assertEquals(2, lines.size(), "one report line per offending file: " + run.output());
        for (String line : lines) {
            assertFalse(line.contains(firstToken), "plaintext token leaked into report: " + line);
            assertFalse(line.contains(secondToken), "plaintext token leaked into report: " + line);
        }
    }

    private GuardRun runGuard(Path tree) throws IOException, InterruptedException {
        return runGuard(tree, Path.of(BLOCKED_HASHES));
    }

    private GuardRun runGuard(Path tree, Path blockedHashes) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                GUARD_SCRIPT,
                "--root",
                tree.toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardRun(exitCode, output);
    }

    private Path writeBlockedHashes(Path tree, String... tokens) throws IOException {
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < tokens.length; i++) {
            json.append("    \"").append(sha256Hex(tokens[i])).append("\"");
            if (i < tokens.length - 1) {
                json.append(',');
            }
            json.append('\n');
        }
        json.append("  ]\n}\n");
        Path file = tree.resolve("blocked_hashes.json");
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private record GuardRun(int exitCode, String output) {}
}
