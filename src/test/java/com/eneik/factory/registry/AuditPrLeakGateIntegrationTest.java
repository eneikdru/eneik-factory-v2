package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Integration test: drives {@code scripts/audit_pr.py} against a seeded leaking
 * tree and asserts the PR step is refused with a non-zero exit code.
 *
 * <p>If {@code scripts/audit_pr.py} is not present in this branch, the test is
 * skipped rather than silently passing: a skipped gate is reported as skipped,
 * never as a green pass (Tarski T-schema: PASS is true only when the condition
 * was actually exercised).</p>
 */
class AuditPrLeakGateIntegrationTest {

    private static final Path AUDIT_SCRIPT = Path.of("scripts", "audit_pr.py");

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTree() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.isRegularFile(AUDIT_SCRIPT),
                "scripts/audit_pr.py not present in this branch; gate integration deferred");

        String blockedToken = "audit-injected-leak-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(
                registry,
                ("{\"blocked_hashes\": [\"" + digest + "\"]}")
                        .getBytes(StandardCharsets.UTF_8));

        Path tree = Files.createDirectories(tempDir.resolve("seeded-tree"));
        Files.write(
                tree.resolve("Leak.md"),
                ("# notes\n\n" + blockedToken + "\n").getBytes(StandardCharsets.UTF_8));

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(AUDIT_SCRIPT.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish in 120s");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertNotEquals(0, process.exitValue(), "audit_pr.py must refuse a leaking tree: " + output);
        assertTrue(
                output.toLowerCase().contains("leak") || output.toLowerCase().contains("refus"),
                "audit output must name the refusal reason: " + output);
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
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
        }
    }
}
