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
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a seeded tree and assert that the guard
 * refuses (non-zero exit) and that its report names only the hash and the file path. A guard that
 * only passes on a clean tree has not been shown to fail when it must (Popper D008).
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "zq-blocked-token-fixture-7f3a";

    @TempDir
    Path tempDir;

    @Test
    void sha256OfBlockedTokenIsStableAndHexEncoded() throws Exception {
        String hash = sha256Hex(BLOCKED_TOKEN);
        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertEquals(hash, sha256Hex(BLOCKED_TOKEN));
        assertNotEquals(hash, sha256Hex(BLOCKED_TOKEN + "x"));
    }

    @Test
    void guardRefusesSeededLeakingTreeWithNonZeroExit() throws Exception {
        Path repoRoot = seedLeakingTree();
        GuardResult result = runGuard(repoRoot);

        assertNotEquals(0, result.exitCode(), "guard must refuse a leaking tree");
        assertTrue(result.combinedOutput().toLowerCase().contains("leak")
                        || result.combinedOutput().toLowerCase().contains("blocked"),
                "guard output must name the leak condition, was: " + result.combinedOutput());
    }

    @Test
    void guardReportNamesOnlyHashAndPathNeverPlaintext() throws Exception {
        Path repoRoot = seedLeakingTree();
        GuardResult result = runGuard(repoRoot);

        String output = result.combinedOutput();
        assertFalse(output.contains(BLOCKED_TOKEN),
                "report must never echo the plaintext blocked token");
        assertTrue(output.contains(sha256Hex(BLOCKED_TOKEN)),
                "report must name the blocked hash, was: " + output);
        assertTrue(output.contains("leaking.txt"),
                "report must name the offending file path, was: " + output);
    }

    @Test
    void guardPassesCleanTreeWithZeroMatches() throws Exception {
        Path repoRoot = tempDir.resolve("clean");
        Files.createDirectories(repoRoot.resolve("docs"));
        Files.writeString(repoRoot.resolve("docs/clean.txt"), "nothing blocked here\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot);
        assertEquals(0, result.exitCode(),
                "clean tree must pass, output: " + result.combinedOutput());
    }

    private Path seedLeakingTree() throws IOException {
        Path repoRoot = tempDir.resolve("leaking");
        Files.createDirectories(repoRoot.resolve("docs"));
        Files.writeString(repoRoot.resolve("docs/leaking.txt"),
                "prefix " + BLOCKED_TOKEN + " suffix\n", StandardCharsets.UTF_8);
        return repoRoot;
    }

    private GuardResult runGuard(Path repoRoot) throws Exception {
        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(repoRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.directory(repoRoot.toFile());
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in time");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from "
                + Path.of("").toAbsolutePath());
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

    private record GuardResult(int exitCode, String combinedOutput) {
    }
}
