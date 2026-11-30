package com.eneik.factory.security;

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
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive the PR audit entry point against a seeded leaking tree and require
 * the PR step to be refused with a non-zero exit code.
 *
 * <p>This is the falsification counterpart to the clean-tree end-to-end run: it proves the
 * gate is reachable from its own defect (a real leaking tree), not merely wired in.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String FIXTURE_TOKEN = "fixture-blocked-token-7f3a9c";

    @Test
    void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir) throws IOException {
        Path tree = tempDir.resolve("repo");
        Files.createDirectories(tree.resolve("docs"));
        Files.writeString(
                tree.resolve("docs/leaking.md"),
                "# notes\n" + FIXTURE_TOKEN + "\n",
                StandardCharsets.UTF_8);

        String hash = sha256Hex(FIXTURE_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"hashes\":[\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path auditScript = locateAuditScript();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(auditScript.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for audit_pr.py", interrupted);
        }

        assertNotEquals(0, exitCode, "audit_pr.py must refuse a leaking tree, output: " + output);
        assertTrue(
                output.contains(hash) || output.toLowerCase(Locale.ROOT).contains("leak"),
                "audit output must identify the leak by hash or by name, output: " + output);
    }

    private static Path locateAuditScript() throws IOException {
        Path direct = Path.of("scripts", "audit_pr.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "audit_pr.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IOException("scripts/audit_pr.py not found from working directory");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", impossible);
        }
    }
}
