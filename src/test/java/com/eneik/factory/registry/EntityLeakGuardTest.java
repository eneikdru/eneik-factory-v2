package com.eneik.factory.registry;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end coverage for the blind SHA-256 leak guard
 * ({@code scripts/entity_leak_guard.py}).
 *
 * <p>The guard is exercised as a real subprocess so the assertions are about
 * observable behaviour (exit code, stdout, stderr) rather than about a mocked
 * call. The blocked value is generated inside the test and never written to
 * the repository: it exists only in a temporary directory and in the digest
 * registry the test itself creates.</p>
 *
 * <p>Falsification targets:</p>
 * <ul>
 *   <li>a seeded leak must abort the run (exit 1) and name file + line;</li>
 *   <li>the blocked value must never appear in the guard's output;</li>
 *   <li>a clean tree must pass (exit 0);</li>
 *   <li>a malformed registry must fail closed (exit 2), never silently pass.</li>
 * </ul>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** A synthetic token that is not a real entity name. */
    private static final String INJECTED_TOKEN = "Zq7SyntheticLeakProbe";

    @Test
    void seededLeakAbortsTheRunAndNamesFileAndLineWithoutPrintingTheValue(@TempDir Path tmp)
            throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Path registry = writeRegistry(tmp, INJECTED_TOKEN);

        Path clean = repo.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        Path offending = repo.resolve("offending.txt");
        Files.writeString(
                offending,
                "first line is fine\nsecond line carries " + INJECTED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry);

        assertEquals(1, result.exitCode, "a seeded leak must abort with exit code 1");
        assertTrue(
                result.stdout.contains("LEAK"),
                "operator must see a LEAK line, got: " + result.stdout);
        assertTrue(
                result.stdout.contains(offending.toString()),
                "operator must see the offending file path, got: " + result.stdout);
        assertTrue(
                result.stdout.contains(":2"),
                "operator must see the offending line number, got: " + result.stdout);
        assertFalse(
                result.stdout.contains(INJECTED_TOKEN),
                "the blocked value must never be printed, got: " + result.stdout);
        assertFalse(
                result.stderr.contains(INJECTED_TOKEN),
                "the blocked value must never be printed to stderr, got: " + result.stderr);
    }

    @Test
    void cleanTreePassesWithExitCodeZero(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Path registry = writeRegistry(tmp, INJECTED_TOKEN);
        Files.writeString(repo.resolve("clean.txt"), "all clear\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry);

        assertEquals(0, result.exitCode, "a clean tree must exit 0, got: " + result.stdout);
        assertTrue(result.stdout.contains("CLEAN"), "report must state CLEAN");
        assertFalse(result.stdout.contains("LEAK DETECTED"));
    }

    @Test
    void jsonReportCarriesPathLineAndHashPrefixButNoPlaintext(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Path registry = writeRegistry(tmp, INJECTED_TOKEN);
        Path offending = repo.resolve("leak.md");
        Files.writeString(offending, "intro\n" + INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry, "--json");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.contains("\"leaked\": true"), result.stdout);
        assertTrue(result.stdout.contains("hash_prefix"), result.stdout);
        assertTrue(result.stdout.contains(offending.toString()), result.stdout);
        assertFalse(result.stdout.contains(INJECTED_TOKEN), result.stdout);
    }

    @Test
    void malformedRegistryFailsClosedWithExitCodeTwo(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Files.writeString(repo.resolve("clean.txt"), "all clear\n", StandardCharsets.UTF_8);

        Path registry = tmp.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-sha256-digest\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry);

        assertEquals(2, result.exitCode, "a malformed registry must fail closed");
        assertTrue(
                result.stderr.contains("entity_leak_guard"),
                "operator must see a guard error, got: " + result.stderr);
    }

    @Test
    void missingRegistryFailsClosedWithExitCodeTwo(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Files.writeString(repo.resolve("clean.txt"), "all clear\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, tmp.resolve("does-not-exist.json"));

        assertEquals(2, result.exitCode, "a missing registry must fail closed");
    }

    @Test
    void multiWordBlockedNameIsMatchedAcrossSeparators(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        String blockedName = "Zq7 Synthetic Probe";
        Path registry = writeRegistry(tmp, blockedName);
        Path offending = repo.resolve("prompt.prompt");
        Files.writeString(offending, "context: " + blockedName + "\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry);

        assertEquals(1, result.exitCode, "adjacent-token names must still match");
        assertTrue(result.stdout.contains(offending.toString()), result.stdout);
        assertFalse(result.stdout.contains(blockedName), result.stdout);
    }

    @Test
    void quietModeSuppressesTheReportButKeepsTheExitCode(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Path registry = writeRegistry(tmp, INJECTED_TOKEN);
        Files.writeString(repo.resolve("leak.txt"), INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry, "--quiet");

        assertEquals(1, result.exitCode);
        assertTrue(result.stdout.isBlank(), "quiet mode must print nothing, got: " + result.stdout);
    }

    @Test
    void guardDoesNotScanItsOwnOrchestratorBookkeepingDirectory(@TempDir Path tmp) throws Exception {
        Path repo = Files.createDirectories(tmp.resolve("repo"));
        Path registry = writeRegistry(tmp, INJECTED_TOKEN);
        Path bookkeeping = Files.createDirectories(repo.resolve(".eneik"));
        Files.writeString(
                bookkeeping.resolve("record.txt"),
                INJECTED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, registry);

        assertEquals(0, result.exitCode, ".eneik must be skipped, got: " + result.stdout);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path dir, String... plaintextNames) throws Exception {
        List<String> digests = new ArrayList<>();
        for (String name : plaintextNames) {
            digests.add(sha256Hex(name));
        }
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");

        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    private static GuardResult runGuard(Path root, Path registry, String... extraArgs)
            throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard subprocess must terminate within 60s");

        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static final class GuardResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
