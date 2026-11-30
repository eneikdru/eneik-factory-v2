package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive scripts/audit_pr.py against a seeded leaking tree and
 * assert the PR step is refused with a non-zero exit code.
 *
 * <p>If scripts/audit_pr.py is not present in this branch, the test is skipped
 * (assumption) rather than failing, because the audit script is owned by a
 * sibling slice. The guard-level falsification is covered unconditionally by
 * {@link EntityLeakGuardFalsificationTest}.
 */
class AuditPrLeakGateIntegrationTest {

    private static final Path AUDIT_PR = Path.of("scripts", "audit_pr.py");

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTree() throws Exception {
        assumeTrue(
                Files.isRegularFile(AUDIT_PR),
                "scripts/audit_pr.py not present in this branch; guard-level falsification covers the gate");

        String blockedToken = "InjectedBlockedToken" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}\n",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("seeded_leak.java");
        Files.writeString(
                leakingFile,
                "class SeededLeak { String s = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                AUDIT_PR.toString(),
                "--root",
                tempDir.toString(),
                "--registry",
                registry.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 120s");
        }

        int exitCode = process.exitValue();
        assertTrue(exitCode != 0, "audit_pr.py must refuse a leaking tree; stdout=" + stdout + " stderr=" + stderr);
        assertFalse(stdout.contains(blockedToken), "audit output must never print the plaintext token");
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
