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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for scripts/entity_leak_guard.py.
 *
 * <p>Popper D008: a green run only proves the guard did not fail on a clean tree. These tests
 * deliberately inject a blocked hash token into a fixture tree and assert the guard refuses the
 * run (non-zero exit) and reports only the hash and file path, never the plaintext token.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_PLAINTEXT = "ZephyrionQuasarBlockedToken";

    private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{64}");

    @TempDir
    Path tempDir;

    @Test
    void guardRejectsInjectedBlockedHashToken() throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("LeakingFixture.java");
        Files.writeString(
                leakingFile,
                "class LeakingFixture { String token = \"" + BLOCKED_PLAINTEXT + "\"; }",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertNotEquals(0, result.exitCode, "guard must fail on an injected blocked token");
        assertTrue(
                result.stdout.contains(blockedHash),
                "report must name the offending hash; stdout was: " + result.stdout);
        assertTrue(
                result.stdout.contains("LeakingFixture.java"),
                "report must name the offending file path; stdout was: " + result.stdout);
        assertFalse(
                result.stdout.contains(BLOCKED_PLAINTEXT),
                "report must never echo the plaintext blocked token; stdout was: " + result.stdout);
    }

    @Test
    void guardPassesOnCleanTree() throws Exception {
        String blockedHash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                tree.resolve("CleanFixture.java"),
                "class CleanFixture { String token = \"harmless\"; }",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree; stderr: " + result.stderr);
    }

    @Test
    void guardRejectsMalformedCatalogue() throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{ not valid json", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("malformed"));
        Files.writeString(tree.resolve("Any.java"), "class Any {}", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tree, blockedHashes);

        assertNotEquals(0, result.exitCode, "guard must fail closed on a malformed catalogue");
    }

    @Test
    void hashComparisonIsDeterministic() throws Exception {
        String first = sha256Hex(BLOCKED_PLAINTEXT);
        String second = sha256Hex(BLOCKED_PLAINTEXT);
        assertEquals(first, second, "sha256 must be deterministic for the same input");
        assertEquals(64, first.length(), "sha256 hex digest must be 64 characters");
    }

    private GuardResult runGuard(Path tree, Path blockedHashes) throws IOException, InterruptedException {
        Path script = locateGuardScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private Path locateGuardScript() throws IOException {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.exists(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.exists(parent)) {
            return parent;
        }
        throw new IOException("scripts/entity_leak_guard.py not found from working directory "
                + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static final class GuardResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
