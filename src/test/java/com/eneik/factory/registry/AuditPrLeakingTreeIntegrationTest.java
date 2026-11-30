package com.eneik.factory.registry;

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
 * Integration test that drives scripts/audit_pr.py against a seeded leaking tree.
 *
 * <p>Proves the PR step is refused (non-zero exit) when the leak guard detects an injected
 * blocked token. The blocked token is generated at runtime; only its SHA-256 digest is written
 * to the registry, so no plaintext blocked name is committed.
 */
class AuditPrLeakingTreeIntegrationTest {

    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesLeakingTreeWithNonZeroExit() throws Exception {
        String blockedToken = "audit-injected-token-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "leak: " + blockedToken, StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(AUDIT_SCRIPT);
        command.add("--registry");
        command.add(registry.toString());
        command.add("--root");
        command.add(tempDir.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr subprocess timed out");
        }

        assertNotEquals(0, process.exitValue(),
                "audit_pr must refuse a leaking tree; output: " + output);
        assertTrue(!output.contains(blockedToken),
                "audit_pr output must never echo the plaintext blocked token");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
