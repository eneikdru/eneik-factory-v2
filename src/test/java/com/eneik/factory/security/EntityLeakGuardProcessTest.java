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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification test for the blind entity leak guard's process boundary.
 *
 * <p>The gate is only proven when it is shown to fail on a leaking tree. This
 * test seeds a temporary tree with a token whose SHA-256 digest is registered
 * as blocked, runs {@code scripts/entity_leak_guard.py} against it, and asserts
 * a non-zero exit code. The plaintext token is derived from a fixed seed and
 * never committed, so no test depends on a blocked name existing in the
 * repository.
 */
class EntityLeakGuardProcessTest {

    private static final String SEED_TOKEN = "fixture-blocked-token-7f3a";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static int runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path guard = repoRoot().resolve("scripts/entity_leak_guard.py");
        ProcessBuilder builder = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--quiet");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        assertTrue(process.waitFor(120, TimeUnit.SECONDS), "guard must terminate");
        return process.exitValue();
    }

    @Test
    void leakingTreeIsRefusedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(repoRoot() != null, "guard script must be present in the working tree");

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"" + sha256Hex(SEED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("leaking.py"),
                "value = '" + SEED_TOKEN + "'\n",
                StandardCharsets.UTF_8);

        int exitCode = runGuard(tempDir, registry);

        assertNotEquals(0, exitCode, "a seeded leaking tree must fail the gate");
    }

    @Test
    void cleanTreePassesWithZeroExit(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(repoRoot() != null, "guard script must be present in the working tree");

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"" + sha256Hex(SEED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("clean.py"),
                "value = 'nothing-to-see'\n",
                StandardCharsets.UTF_8);

        int exitCode = runGuard(tempDir, registry);

        assertEquals(0, exitCode, "a clean tree must pass the gate");
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws IOException {
        Path root = repoRoot();
        Assumptions.assumeTrue(root != null, "guard script must be present in the working tree");

        Path registry = root.resolve("docs/factory-2.0/blocked_hashes.json");
        Assumptions.assumeTrue(Files.isRegularFile(registry), "blocked-hash registry must exist");

        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertFalse(content.contains(SEED_TOKEN), "registry must never contain a plaintext name");

        List<String> lines = content.lines().toList();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("\"") && trimmed.endsWith("\",") || trimmed.endsWith("\"")) {
                String candidate = trimmed.replaceAll("[\",]", "").trim();
                if (candidate.isEmpty() || candidate.startsWith("_")) {
                    continue;
                }
                assertTrue(candidate.matches("[0-9a-f]{64}"),
                        "every registry entry must be a lowercase SHA-256 hex digest");
            }
        }
    }
}
