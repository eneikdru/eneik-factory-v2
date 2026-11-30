package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard.
 *
 * <p>Popper (BARCAN-TAG-06): a green run on a clean tree is not evidence that the
 * guard works. These tests deliberately inject a blocked token into a fixture tree
 * and assert that the guard FAILS (non-zero exit) and that its report names only
 * the hash and the file path — never the plaintext token.</p>
 *
 * <p>The guard is a Python script ({@code scripts/entity_leak_guard.py}); it is
 * driven here as an external process so the test cannot drift from the real
 * implementation surface. No Java binding to the guard exists or is assumed.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final Path REPO_ROOT = locateRepoRoot();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");

    @Test
    @DisplayName("guard refuses a tree containing an injected blocked token")
    void guardRefusesInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT),
                "entity_leak_guard.py not present in this checkout");
        Assumptions.assumeTrue(Files.isRegularFile(BLOCKED_HASHES),
                "blocked_hashes.json not present in this checkout");

        String blockedToken = firstBlockedPlaintextToken();
        Assumptions.assumeTrue(blockedToken != null && !blockedToken.isEmpty(),
                "no plaintext blocked token available to inject");

        Path leakingFile = tempDir.resolve("leaking_fixture.txt");
        Files.writeString(leakingFile,
                "harmless preamble\n" + blockedToken + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir);

        assertNotEquals(0, result.exitCode,
                "guard must exit non-zero when a blocked token is present; stdout="
                        + result.stdout + " stderr=" + result.stderr);

        String combined = result.stdout + "\n" + result.stderr;
        assertFalse(combined.contains(blockedToken),
                "guard report must not echo the plaintext blocked token");
        assertTrue(combined.toLowerCase().contains("leaking_fixture.txt")
                        || combined.toLowerCase().contains("leaking_fixture"),
                "guard report must name the offending file path; got: " + combined);
    }

    @Test
    @DisplayName("guard passes a clean fixture tree")
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT),
                "entity_leak_guard.py not present in this checkout");

        Files.writeString(tempDir.resolve("clean_fixture.txt"),
                "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir);

        assertEquals(0, result.exitCode,
                "guard must exit zero on a clean tree; stdout="
                        + result.stdout + " stderr=" + result.stderr);
    }

    @Test
    @DisplayName("guard is deterministic across repeated runs on the same fixture")
    void guardIsDeterministic(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT),
                "entity_leak_guard.py not present in this checkout");

        Files.writeString(tempDir.resolve("clean_fixture.txt"),
                "stable content\n", StandardCharsets.UTF_8);

        ProcessResult first = runGuard(tempDir);
        ProcessResult second = runGuard(tempDir);

        assertEquals(first.exitCode, second.exitCode,
                "guard exit code must be deterministic on identical input");
    }

    private static ProcessResult runGuard(Path targetDir) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(resolvePython());
        command.add(GUARD_SCRIPT.toAbsolutePath().toString());
        command.add("--root");
        command.add(targetDir.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(REPO_ROOT.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String resolvePython() {
        String fromEnv = System.getenv("PYTHON");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        return "python3";
    }

    /**
     * Reads the first plaintext token from blocked_hashes.json if the file exposes
     * one. The guard's contract is hash-based, so a plaintext token may not be
     * present; in that case the injection test is skipped rather than faked.
     */
    private static String firstBlockedPlaintextToken() throws IOException {
        String json = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        int idx = json.indexOf("\"plaintext\"");
        if (idx < 0) {
            idx = json.indexOf("\"token\"");
        }
        if (idx < 0) {
            return null;
        }
        int colon = json.indexOf(':', idx);
        if (colon < 0) {
            return null;
        }
        int quoteStart = json.indexOf('"', colon + 1);
        if (quoteStart < 0) {
            return null;
        }
        int quoteEnd = json.indexOf('"', quoteStart + 1);
        if (quoteEnd < 0) {
            return null;
        }
        return json.substring(quoteStart + 1, quoteEnd);
    }

    private static Path locateRepoRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 8 && current != null; i++) {
            if (Files.isDirectory(current.resolve("scripts"))
                    && Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return Paths.get("").toAbsolutePath();
    }

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
