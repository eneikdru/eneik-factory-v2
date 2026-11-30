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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the blind SHA-256 leak guard contract: an injected blocked token
 * makes the guard exit non-zero and report only path, line and hash prefix,
 * while a clean tree exits zero and reports how much was compared.
 */
class EntityLeakGuardTest {

    private static final String GUARD = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenFailsAndReportsOnlyHashPrefix() throws Exception {
        String blockedName = "ZetaBlockedEntityName";
        String digest = sha256Hex(blockedName);

        Path catalogue = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                catalogue,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path target = tempDir.resolve("leaky.java");
        Files.writeString(
                target,
                "class Leaky {\n    String name = \"" + blockedName + "\";\n}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, catalogue);

        assertNotEquals(0, result.exitCode, "guard must exit non-zero on a leak");
        assertTrue(result.stdout.contains("leaky.java:2"), "report must name file and line");
        assertTrue(
                result.stdout.contains(digest.substring(0, 12)),
                "report must include the hash prefix");
        assertFalse(
                result.stdout.contains(blockedName),
                "report must never contain the plaintext blocked name");
        assertFalse(
                result.stderr.contains(blockedName),
                "stderr must never contain the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        Path catalogue = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                catalogue,
                "{\"blocked_hashes\": [\"" + sha256Hex("SomeOtherName") + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = tempDir.resolve("clean.java");
        Files.writeString(clean, "class Clean { int value = 1; }\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, catalogue);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("file(s) scanned"), "report must state files scanned");
        assertTrue(result.stdout.contains("hash(es) compared"), "report must state hashes compared");
    }

    private ProcessResult runGuard(Path root, Path catalogue) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD);
        command.add("--root");
        command.add(root.toString());
        command.add("--blocked-hashes");
        command.add(catalogue.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
