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
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is only trustworthy if it is proven to fail when a blocked token
 * is present. These tests build a seeded leaking tree in a temp directory, run
 * the real script against it, and assert a non-zero exit code plus a report
 * that names only the hash prefix and the file path.
 *
 * <p>No plaintext blocked name is committed: the fixture token is generated at
 * test time and its digest is written into a temp registry.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean pythonAvailable() {
        try {
            Process process = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            return process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private static Path guardScript() {
        return Path.of(GUARD).toAbsolutePath().normalize();
    }

    private static int runGuard(Path root, Path registry, Path output) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                guardScript().toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--json");
        builder.redirectErrorStream(true);
        builder.redirectOutput(output.toFile());
        Process process = builder.start();
        if (!process.waitFor(120, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard timed out");
        }
        return process.exitValue();
    }

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path temp) throws Exception {
        Assumptions.assumeTrue(pythonAvailable(), "python3 is required to exercise the leak guard");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript()), "leak guard script must exist");

        // Seeded fixture: a token generated here, never committed in plaintext.
        String blockedToken = "fixtureblockedtoken" + Long.toHexString(0x5EEDL);
        Path tree = Files.createDirectories(temp.resolve("tree"));
        Path leaking = tree.resolve("leaking.py");
        Files.writeString(leaking, "value = \"" + blockedToken + "\"\n", StandardCharsets.UTF_8);

        Path registry = temp.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + sha256Hex(blockedToken) + "\"]}",
                StandardCharsets.UTF_8);

        Path output = temp.resolve("report.json");
        int exitCode = runGuard(tree, registry, output);

        assertNotEquals(0, exitCode, "guard must return non-zero when a blocked token is present");
        String report = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(report.contains("\"leaked\": true"), "report must flag the leak");
        assertTrue(report.contains("leaking.py"), "report must name the file path");
        assertTrue(report.contains(sha256Hex(blockedToken).substring(0, 12)),
                "report must name the hash prefix");
        assertFalse(report.contains(blockedToken),
                "report must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit(@TempDir Path temp) throws Exception {
        Assumptions.assumeTrue(pythonAvailable(), "python3 is required to exercise the leak guard");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript()), "leak guard script must exist");

        Path tree = Files.createDirectories(temp.resolve("clean"));
        Files.writeString(tree.resolve("clean.py"), "value = 1\n", StandardCharsets.UTF_8);

        Path registry = temp.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + sha256Hex("neverpresenttoken") + "\"]}",
                StandardCharsets.UTF_8);

        Path output = temp.resolve("report.json");
        int exitCode = runGuard(tree, registry, output);

        assertEquals(0, exitCode, "guard must return zero on a clean tree");
        String report = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(report.contains("\"leaked\": false"), "clean report must not flag a leak");
    }

    @Test
    void registryRejectsPlaintextEntry(@TempDir Path temp) throws Exception {
        Assumptions.assumeTrue(pythonAvailable(), "python3 is required to exercise the leak guard");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript()), "leak guard script must exist");

        Path tree = Files.createDirectories(temp.resolve("tree"));
        Files.writeString(tree.resolve("clean.py"), "value = 1\n", StandardCharsets.UTF_8);

        Path registry = temp.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"not-a-hash\"]}",
                StandardCharsets.UTF_8);

        Path output = temp.resolve("report.json");
        int exitCode = runGuard(tree, registry, output);

        assertEquals(2, exitCode, "a registry containing plaintext must be a config error");
    }

    @Test
    void committedRegistryContainsOnlyHexDigests() throws IOException {
        Path registry = Path.of("docs/factory-2.0/blocked_hashes.json");
        Assumptions.assumeTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        List<String> offenders = new ArrayList<>();
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("\"") && trimmed.endsWith("\",") || trimmed.endsWith("\"")) {
                String value = trimmed.replaceAll("^\"|\",?$", "");
                if (value.isEmpty() || value.startsWith("_") || value.startsWith("{") || value.startsWith("}")) {
                    continue;
                }
                if (!value.matches("[0-9a-f]{64}")) {
                    offenders.add(value);
                }
            }
        }
        assertTrue(offenders.isEmpty(),
                "committed registry must contain only SHA-256 hex digests, found: " + offenders);
    }
}
