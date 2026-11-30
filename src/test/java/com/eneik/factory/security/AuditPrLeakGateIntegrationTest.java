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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree and asserts the PR
 * step is refused with a non-zero exit code.
 *
 * <p>The leaking tree is generated at runtime into a temporary directory; the blocked token is
 * never committed in plaintext, only its digest is written into the temporary catalogue.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";
    private static final String BLOCKED_TOKEN = "zq7-audit-blocked-" + Long.toHexString(0xA0D17L);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("audit_pr.py refuses the PR step on a seeded leaking tree")
    void auditPrRefusesLeakingTree() throws Exception {
        Path repoRoot = tempDir.resolve("repo");
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Path report = tempDir.resolve("audit-report.json");

        Files.createDirectories(repoRoot.resolve("docs"));
        Files.writeString(repoRoot.resolve("docs/leaking.md"),
                "seeded leak\n" + BLOCKED_TOKEN + "\n", StandardCharsets.UTF_8);
        Files.writeString(blockedHashes,
                "{\n  \"blocked_hashes\": [\n    \"" + sha256(BLOCKED_TOKEN) + "\"\n  ]\n}\n",
                StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(AUDIT_SCRIPT);
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--report");
        command.add(report.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(180, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 180s");
        }

        assertNotEquals(0, process.exitValue(),
                "audit_pr.py must refuse the PR step on a leaking tree; output was:\n" + output);
        assertTrue(output.toLowerCase().contains("leak") || output.toLowerCase().contains("blocked")
                        || Files.exists(report),
                "refusal must be observable in output or report; output was:\n" + output);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
