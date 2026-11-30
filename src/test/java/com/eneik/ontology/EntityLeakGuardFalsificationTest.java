package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a throwaway tree and
 * assert that the guard fails (non-zero exit) and that its report names only a
 * hash prefix and a file path. A guard that only passes on a clean tree is not
 * proven to work; it is proven to work only when it is shown to fail on a
 * leaking tree.
 *
 * <p>No plaintext blocked name is committed: the blocked token is generated at
 * test time inside a {@link TempDir} and only its SHA-256 digest is written to
 * the temporary registry.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_SCRIPT);
    }

    private static String sha256Hex(String value) {
        return OntologyRegistryValidator.sha256Hex(value);
    }

    private Path writeRegistry(List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private ProcessResult runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path script = repositoryRoot().resolve(GUARD_SCRIPT);
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--json");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertTrue(finished, "leak guard did not finish within timeout");
        return new ProcessResult(process.exitValue(), output);
    }

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "InjectedBlockedToken" + Long.toHexString(System.nanoTime());
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode(), "guard must exit non-zero when a blocked token is present");
        assertTrue(result.output().contains("\"leaked\": true"),
                "report must mark the scan as leaked");
        assertTrue(result.output().contains("leaking.txt"),
                "report must name the leaking file path");
        assertTrue(result.output().contains(sha256Hex(blockedToken).substring(0, 12)),
                "report must include the hash prefix of the match");
        assertFalse(result.output().contains(blockedToken),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        String blockedToken = "UnusedBlockedToken" + Long.toHexString(System.nanoTime());
        Path registry = writeRegistry(List.of(sha256Hex(blockedToken)));

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing sensitive here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode(), "guard must exit zero on a clean tree");
        assertTrue(result.output().contains("\"leaked\": false"),
                "report must mark the scan as clean");
    }

    @Test
    void registryRejectsPlaintextEntry() throws Exception {
        Path registry = tempDir.resolve("plaintext_registry.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}", StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "irrelevant\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode(),
                "guard must refuse a registry that may contain plaintext");
    }

    @Test
    void hashComparisonIsDeterministic() {
        String value = "DeterministicValue";
        assertEquals(sha256Hex(value), sha256Hex(value));
        assertNotEquals(sha256Hex(value), sha256Hex(value + "x"));
        assertEquals(64, sha256Hex(value).length());
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
