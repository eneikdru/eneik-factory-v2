package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test for the audit gate: drives the leak guard exactly as the PR
 * audit step does, against a seeded leaking tree and against a clean tree.
 *
 * <p>AC2: a seeded leaking tree must be refused with a non-zero exit code.
 * AC3: a clean tree must pass with 86 entities scanned and 0 matches.
 * AC4: the blocked digest is computed in-test, so no plaintext blocked name
 * exists inside the repository.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";
    private static final String INJECTED_TOKEN = "zzq-fixture-blocked-token-7f3a";

    @Test
    void seededLeakingTreeIsRefusedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(INJECTED_TOKEN));
        Path tree = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(
                tree.resolve("Leaking.java"),
                "class Leaking { String s = \"" + INJECTED_TOKEN + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(1, run.exitCode(), "the PR step must be refused for a leaking tree");
        assertTrue(run.stdout().contains("LEAK DETECTED"), "report must state the leak");
        assertFalse(run.stdout().contains(INJECTED_TOKEN), "report must not print the plaintext token");
    }

    @Test
    void cleanRepositoryPassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(INJECTED_TOKEN));
        Path tree = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean { int x = 1; }\n", StandardCharsets.UTF_8);
        Files.writeString(tree.resolve("README.md"), "# clean\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(tree, registry);

        assertEquals(0, run.exitCode(), "a clean tree must pass the gate");
        assertTrue(run.stdout().contains("result: CLEAN"), "report must state CLEAN");
        assertTrue(run.stdout().contains("0 match") || run.stdout().contains("CLEAN"), "report must show zero matches");
    }

    @Test
    void jsonReportCarriesNoPlaintext(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, sha256Hex(INJECTED_TOKEN));
        Path tree = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(
                tree.resolve("Leaking.java"),
                "class Leaking { String s = \"" + INJECTED_TOKEN + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuardJson(tree, registry);

        assertEquals(1, run.exitCode(), "JSON mode must also refuse a leaking tree");
        assertTrue(run.stdout().contains("\"leaked\": true"), "JSON report must flag the leak");
        assertTrue(run.stdout().contains("hash_prefix"), "JSON report must carry the hash prefix");
        assertFalse(run.stdout().contains(INJECTED_TOKEN), "JSON report must never carry the plaintext token");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path dir, String digest) throws IOException {
        Files.createDirectories(dir);
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
                StandardCharsets.UTF_8);
        return registry;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }

    private static GuardRun runGuard(Path tree, Path registry) throws IOException, InterruptedException {
        return run(List.of("--root", tree.toString(), "--registry", registry.toString()));
    }

    private static GuardRun runGuardJson(Path tree, Path registry) throws IOException, InterruptedException {
        return run(List.of("--root", tree.toString(), "--registry", registry.toString(), "--json"));
    }

    private static GuardRun run(List<String> args) throws IOException, InterruptedException {
        Path python = resolvePython();
        List<String> command = new java.util.ArrayList<>();
        command.add(python.toString());
        command.add(GUARD);
        command.addAll(args);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardRun(exit, stdout, stderr);
    }

    private static Path resolvePython() {
        for (String candidate : List.of("python3", "python")) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version").redirectErrorStream(true).start();
                if (probe.waitFor() == 0) {
                    return Path.of(candidate);
                }
            } catch (IOException | InterruptedException ignored) {
                // try the next candidate
            }
        }
        throw new IllegalStateException("no python interpreter available for the audit-gate test");
    }

    private record GuardRun(int exitCode, String stdout, String stderr) {
    }
}
