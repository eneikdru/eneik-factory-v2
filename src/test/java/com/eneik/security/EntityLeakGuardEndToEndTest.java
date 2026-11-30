package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the real local verification runner
 * ({@code scripts/entity_leak_guard.py}) against a repository that contains a
 * leak. The run must abort before commit (non-zero exit), and the operator
 * must see the offending file and line without the blocked value being
 * printed.
 *
 * <p>This test is skipped when no Python 3 interpreter is available on the
 * host, so it never produces a false green on a machine that cannot run the
 * guard. When it does run, it asserts on the real process exit code and real
 * stdout/stderr, not on a mock.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "eneik-e2e-salt";

    @Test
    @EnabledIf("com.eneik.security.EntityLeakGuardEndToEndTest#pythonAvailable")
    void leakyRepositoryAbortsBeforeCommitAndHidesTheValue(@TempDir Path repoRoot) throws Exception {
        String blockedToken = "ENT-055";
        Path guardScript = locateGuardScript();
        assertTrue(Files.exists(guardScript), "guard script must exist: " + guardScript);

        Path blockedDir = repoRoot.resolve("docs/factory-2.0");
        Files.createDirectories(blockedDir);
        Files.writeString(blockedDir.resolve("blocked_hashes.json"),
                "[\"" + sha256Hex(SALT + blockedToken) + "\"]\n", StandardCharsets.UTF_8);

        Path leaky = repoRoot.resolve("src/main/java/com/eneik/registry/EntityRegistry.java");
        Files.createDirectories(leaky.getParent());
        Files.writeString(leaky,
                "class EntityRegistry {\n    String id = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                pythonExecutable(), guardScript.toString(),
                "--root", repoRoot.toString(),
                "--blocked", blockedDir.resolve("blocked_hashes.json").toString(),
                "--salt", SALT);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertTrue(finished, "guard run must terminate within 60s");

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.exitValue();

        assertTrue(exit != 0, "leaky repository must abort before commit, output was: " + output);
        assertTrue(output.contains("EntityRegistry.java"),
                "operator must see the offending file, output was: " + output);
        assertTrue(output.contains(":2") || output.contains("line 2"),
                "operator must see the offending line, output was: " + output);
        assertFalse(output.contains(blockedToken),
                "blocked value must never be printed, output was: " + output);
    }

    @Test
    @EnabledIf("com.eneik.security.EntityLeakGuardEndToEndTest#pythonAvailable")
    void cleanRepositoryPasses(@TempDir Path repoRoot) throws Exception {
        String blockedToken = "ENT-055";
        Path guardScript = locateGuardScript();

        Path blockedDir = repoRoot.resolve("docs/factory-2.0");
        Files.createDirectories(blockedDir);
        Files.writeString(blockedDir.resolve("blocked_hashes.json"),
                "[\"" + sha256Hex(SALT + blockedToken) + "\"]\n", StandardCharsets.UTF_8);

        Path clean = repoRoot.resolve("src/main/java/com/eneik/registry/EntityRegistry.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class EntityRegistry { String id = \"ENT-999\"; }\n",
                StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                pythonExecutable(), guardScript.toString(),
                "--root", repoRoot.toString(),
                "--blocked", blockedDir.resolve("blocked_hashes.json").toString(),
                "--salt", SALT);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertTrue(finished, "guard run must terminate within 60s");
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertEquals(0, process.exitValue(), "clean repository must pass, output was: " + output);
    }

    // --- helpers ---

    static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder(pythonExecutable(), "--version")
                    .redirectErrorStream(true).start();
            boolean done = p.waitFor(10, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private static String pythonExecutable() {
        String env = System.getenv("PYTHON");
        return env == null || env.isBlank() ? "python3" : env;
    }

    private static Path locateGuardScript() {
        Path cwd = Path.of("").toAbsolutePath();
        for (Path candidate = cwd; candidate != null; candidate = candidate.getParent()) {
            Path script = candidate.resolve("scripts/entity_leak_guard.py");
            if (Files.exists(script)) {
                return script;
            }
        }
        return cwd.resolve("scripts/entity_leak_guard.py");
    }

    private static String sha256Hex(String input) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
