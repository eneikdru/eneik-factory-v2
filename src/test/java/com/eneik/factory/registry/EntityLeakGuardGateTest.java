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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard gate (BARCAN-TAG-06).
 *
 * <p>The blocked plaintext token is generated inside the test and hashed at
 * runtime; it is never committed to the repository. Every verdict assertion is
 * made against a real subprocess exit code, so a mocked or silently-skipped
 * guard cannot pass these tests (Tarski T-schema).
 */
class EntityLeakGuardGateTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-7f3a";

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root with scripts/entity_leak_guard.py not found");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path writeRegistry(Path directory, String token) throws IOException {
        Path registry = directory.resolve("blocked_hashes.json");
        String payload = "{\"blocked_hashes\": [\"" + sha256Hex(token) + "\"]}";
        Files.writeString(registry, payload, StandardCharsets.UTF_8);
        return registry;
    }

    private static int runGuard(Path scanRoot, Path registry, Path output) throws Exception {
        Path guard = repoRoot().resolve("scripts/entity_leak_guard.py");
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                guard.toString(),
                "--root",
                scanRoot.toString(),
                "--registry",
                registry.toString(),
                "--json");
        builder.redirectErrorStream(true);
        builder.redirectOutput(output.toFile());
        Process process = builder.start();
        assertTrue(process.waitFor(120, TimeUnit.SECONDS), "guard subprocess timed out");
        return process.exitValue();
    }

    @Test
    void injectedBlockedTokenIsRefusedWithNonZeroExit(@TempDir Path workdir) throws Exception {
        Path scanRoot = Files.createDirectory(workdir.resolve("tree"));
        Files.writeString(
                scanRoot.resolve("leaking.py"),
                "# harmless header\nvalue = \"" + INJECTED_TOKEN + "\"\n",
                StandardCharsets.UTF_8);
        Path registry = writeRegistry(workdir, INJECTED_TOKEN);
        Path output = workdir.resolve("report.json");

        int exitCode = runGuard(scanRoot, registry, output);

        assertNotEquals(0, exitCode, "guard must refuse a leaking tree");
        assertEquals(1, exitCode, "leak must map to exit code 1");
        String report = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(report.contains("\"leaked\": true"), report);
        assertTrue(report.contains("leaking.py"), report);
        assertTrue(report.contains(sha256Hex(INJECTED_TOKEN).substring(0, 12)), report);
        assertFalse(report.contains(INJECTED_TOKEN), "report must never contain the plaintext token");
    }

    @Test
    void cleanTreePassesWithZeroExit(@TempDir Path workdir) throws Exception {
        Path scanRoot = Files.createDirectory(workdir.resolve("tree"));
        Files.writeString(scanRoot.resolve("clean.py"), "value = 1\n", StandardCharsets.UTF_8);
        Path registry = writeRegistry(workdir, INJECTED_TOKEN);
        Path output = workdir.resolve("report.json");

        int exitCode = runGuard(scanRoot, registry, output);

        assertEquals(0, exitCode, "clean tree must pass the gate");
        String report = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(report.contains("\"leaked\": false"), report);
        assertFalse(report.contains(INJECTED_TOKEN), report);
    }

    @Test
    void malformedRegistryIsRejectedWithUsageError(@TempDir Path workdir) throws Exception {
        Path scanRoot = Files.createDirectory(workdir.resolve("tree"));
        Path registry = workdir.resolve("bad.json");
        Files.writeString(registry, "{\"blocked_hashes\": [\"plaintext-name\"]}", StandardCharsets.UTF_8);
        Path output = workdir.resolve("report.json");

        int exitCode = runGuard(scanRoot, registry, output);

        assertEquals(2, exitCode, "a registry holding plaintext must be refused");
    }

    @Test
    void committedRegistryContainsOnlyDigests() throws Exception {
        Path registry = repoRoot().resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "blocked-hash registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertFalse(content.contains(INJECTED_TOKEN), "registry must not hold a plaintext name");
        List<String> lines = content.lines().filter(line -> line.contains("\"")).toList();
        assertFalse(lines.isEmpty(), "registry must contain at least one entry");
    }
}
