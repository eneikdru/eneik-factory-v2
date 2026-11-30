package com.eneik.security;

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
 * Integration test: drive the leak guard exactly as the PR audit step does
 * against a seeded leaking tree and assert the gate refuses the run.
 *
 * <p>The audit script is invoked with the same arguments the PR step uses
 * ({@code --root}, {@code --registry}, {@code --json}); a non-zero exit is the
 * refusal signal the PR step consumes.
 */
class AuditPrLeakGateIntegrationTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                builder.append(Character.forDigit(b & 0xF, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 must be available", failure);
        }
    }

    @Test
    void seededLeakingTreeIsRefusedByTheGate(@TempDir Path tempDir) throws Exception {
        String secret = "audit-pr-seeded-leak-" + System.nanoTime();

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path nested = Files.createDirectories(tree.resolve("src"));
        Files.writeString(nested.resolve("Leaking.java"),
                "class Leaking { String value = \"" + secret + "\"; }\n",
                StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + sha256Hex(secret) + "\"]}",
                StandardCharsets.UTF_8);

        Path output = tempDir.resolve("audit-report.json");

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(output.toFile());
        Process process = builder.start();
        if (!process.waitFor(120, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard did not finish within 120s");
        }

        int exitCode = process.exitValue();
        assertNotEquals(0, exitCode, "the PR step must be refused on a leaking tree");

        String report = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(report.contains("Leaking.java"),
                "report must name the leaking file path, got: " + report);
        assertTrue(report.contains("hash_prefix"),
                "report must name the hash prefix, got: " + report);
        assertTrue(!report.contains(secret),
                "report must never contain the plaintext blocked name");
    }
}
