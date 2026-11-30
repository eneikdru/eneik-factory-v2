package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the real {@code scripts/entity_leak_guard.py} against a seeded
 * leaking tree and asserts the process exits non-zero.
 *
 * <p>This is the falsification half of the gate: a guard that returns 0 on a leaking tree is
 * worse than no guard, because it manufactures false confidence.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final String FIXTURE_SEED = "eneik-leak-guard-script-integration-seed-v1";
    private static final Path SCRIPT = Paths.get("scripts", "entity_leak_guard.py");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("guard script exits non-zero on a seeded leaking tree")
    void guardScriptRefusesLeakingTree() throws Exception {
        assumeTrue(Files.isRegularFile(SCRIPT), "entity_leak_guard.py not present in this checkout");
        assumeTrue(pythonAvailable(), "python3 not available on PATH");

        String token = deriveToken(FIXTURE_SEED, 0);
        String hash = sha256Hex(token);

        Path tree = tempDir.resolve("leaking-tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(tree.resolve("src/Leak.java"),
                "class Leak {\n    // " + token + "\n}\n", StandardCharsets.UTF_8);

        Path catalogue = tempDir.resolve("blocked_hashes.json");
        Files.writeString(catalogue, "[\"" + hash + "\"]\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, catalogue);

        assertNotEquals(0, result.exitCode(),
                "guard must refuse a leaking tree; stdout=" + result.stdout() + " stderr=" + result.stderr());
        assertTrue(result.stdout().contains(hash) || result.stderr().contains(hash),
                "refusal output must name the offending hash");
    }

    @Test
    @DisplayName("guard script exits zero on a clean tree")
    void guardScriptAcceptsCleanTree() throws Exception {
        assumeTrue(Files.isRegularFile(SCRIPT), "entity_leak_guard.py not present in this checkout");
        assumeTrue(pythonAvailable(), "python3 not available on PATH");

        String token = deriveToken(FIXTURE_SEED, 1);
        String hash = sha256Hex(token);

        Path tree = tempDir.resolve("clean-tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(tree.resolve("src/Clean.java"),
                "class Clean {\n    int value = 42;\n}\n", StandardCharsets.UTF_8);

        Path catalogue = tempDir.resolve("blocked_hashes.json");
        Files.writeString(catalogue, "[\"" + hash + "\"]\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, catalogue);

        assertEquals(0, result.exitCode(),
                "guard must accept a clean tree; stdout=" + result.stdout() + " stderr=" + result.stderr());
    }

    private ProcessResult runGuard(Path tree, Path catalogue) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(SCRIPT.toAbsolutePath().toString());
        command.add("--root");
        command.add(tree.toAbsolutePath().toString());
        command.add("--blocked-hashes");
        command.add(catalogue.toAbsolutePath().toString());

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
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static boolean pythonAvailable() {
        try {
            Process process = new ProcessBuilder("python3", "--version").start();
            return process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String deriveToken(String seed, int index) {
        return "tok_" + sha256Hex(seed + ":" + index).substring(0, 24);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
