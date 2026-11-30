package com.eneik.factory.security;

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
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree
 * and asserts the PR step is refused with a non-zero exit code.
 *
 * <p>If scripts/audit_pr.py is not yet present in this branch, the test is
 * skipped via an assumption so the suite stays green on branches that have
 * not yet wired the guard into the audit script. The guard-level falsification
 * tests in {@link EntityLeakGuardFalsificationTest} remain the hard gate.
 */
class AuditPrLeakGateIntegrationTest {

    private static final Path AUDIT_SCRIPT = Path.of("scripts", "audit_pr.py");

    @TempDir
    Path tempDir;

    @Test
    void seededLeakingTreeIsRefusedByAuditPr() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.isRegularFile(AUDIT_SCRIPT),
                "scripts/audit_pr.py not present on this branch; guard-level tests cover the gate");

        String blockedToken = "audit-pr-blocked-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("repo"));
        Files.writeString(
                tree.resolve("leak.md"),
                "# notes\n\n" + blockedToken + "\n",
                StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(AUDIT_SCRIPT.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py must finish within 120s");

        int exit = process.exitValue();
        assertNotEquals(0, exit, "audit_pr.py must refuse a leaking tree; stdout=" + stdout + " stderr=" + stderr);
        assertTrue(
                stdout.contains("LEAK") || stderr.contains("LEAK"),
                "audit_pr.py must report the leak; stdout=" + stdout + " stderr=" + stderr);
        assertTrue(
                !stdout.contains(blockedToken) && !stderr.contains(blockedToken),
                "audit_pr.py must never print the plaintext blocked token");
    }

    @Test
    void cleanTreeIsAcceptedByAuditPr() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.isRegularFile(AUDIT_SCRIPT),
                "scripts/audit_pr.py not present on this branch");

        String blockedToken = "audit-pr-absent-" + System.nanoTime();
        String digest = sha256Hex(blockedToken);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("clean_repo"));
        Files.writeString(tree.resolve("ok.md"), "# clean\n", StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(AUDIT_SCRIPT.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--registry");
        command.add(registry.toString());

        Process process = new ProcessBuilder(command).start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py must finish within 120s");
        assertEquals(0, process.exitValue(), "clean tree must be accepted; stdout=" + stdout + " stderr=" + stderr);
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
