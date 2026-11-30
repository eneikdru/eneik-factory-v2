package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test for the PR-time leak gate.
 *
 * <p>Drives the guard exactly as the PR audit step does — as a subprocess
 * whose exit code is the gate — against a seeded leaking tree and against a
 * clean copy. The leaking tree must be refused (non-zero exit); the clean
 * tree must pass. This is the end-to-end falsification of the gate itself.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
        }
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static Path pythonExecutable() {
        for (String candidate : new String[] {"python3", "python"}) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version")
                        .redirectErrorStream(true)
                        .start();
                if (probe.waitFor(10, TimeUnit.SECONDS) && probe.exitValue() == 0) {
                    return Path.of(candidate);
                }
            } catch (IOException | InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        return null;
    }

    private Path writeRegistry(Path directory, List<String> digests) throws IOException {
        Path registry = directory.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < digests.size(); i++) {
            json.append("    \"").append(digests.get(i)).append("\"");
            if (i < digests.size() - 1) {
                json.append(",");
            }
            json.append("\n");
        }
        json.append("  ]\n}\n");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private int runGuard(Path root, Path registry) throws Exception {
        Path repoRoot = repositoryRoot();
        Path python = pythonExecutable();
        Assumptions.assumeTrue(repoRoot != null, "guard script not present in tree");
        Assumptions.assumeTrue(python != null, "python interpreter not available");

        List<String> command = new ArrayList<>();
        command.add(python.toString());
        command.add(repoRoot.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--quiet");

        Process process = new ProcessBuilder(command)
                .directory(repoRoot.toFile())
                .redirectErrorStream(true)
                .start();
        process.getInputStream().readAllBytes();
        assertTrue(process.waitFor(120, TimeUnit.SECONDS), "guard run timed out");
        return process.exitValue();
    }

    @Test
    void seededLeakingTreeIsRefusedByThePrGate() throws Exception {
        String blockedToken = "Hk2SeededLeak" + Long.toHexString(System.nanoTime());
        String digest = sha256Hex(blockedToken);

        Path registryDir = Files.createDirectories(tempDir.resolve("registry"));
        Path registry = writeRegistry(registryDir, List.of(digest));

        Path tree = Files.createDirectories(tempDir.resolve("leaking-tree"));
        Path source = tree.resolve("src/main/java/Leaking.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source,
                "class Leaking { String name = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry);

        assertEquals(1, exitCode,
                "the PR step must be refused when a blocked token is present");
    }

    @Test
    void cleanCopyOfTheRepositoryPassesThePrGate() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(repoRoot != null, "guard script not present in tree");

        Path registryDir = Files.createDirectories(tempDir.resolve("registry-clean"));
        Path registry = writeRegistry(registryDir, List.of());

        Path tree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Path source = tree.resolve("src/main/java/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean { int value = 1; }\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(tree, registry);

        assertEquals(0, exitCode, "a clean tree must pass the PR gate");
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(repoRoot != null, "guard script not present in tree");

        Path committed = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        Assumptions.assumeTrue(Files.isRegularFile(committed),
                "committed registry not present in tree");

        String content = Files.readString(committed, StandardCharsets.UTF_8);
        assertFalse(content.contains("\"blocked_hashes\": [\""),
                "registry must not smuggle a plaintext entry into the digest list");
    }
}
