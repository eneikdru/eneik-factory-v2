package com.eneik.qa;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives scripts/audit_pr.py against a seeded leaking tree.
 *
 * <p>The test is skipped when the audit script is not present in this branch, so it
 * never produces a false green: absence of the script is reported as a skip, not a pass.
 */
class AuditPrLeakingTreeIntegrationTest {

    private static final String BLOCKED_TOKEN = "blocked-token-fixture";

    @Test
    @EnabledIf("com.eneik.qa.AuditPrLeakingTreeIntegrationTest#auditScriptPresent")
    void auditPrRefusesLeakingTreeWithNonZeroExit(@TempDir Path root) throws Exception {
        Path script = Path.of("scripts", "audit_pr.py").toAbsolutePath();
        String blockedHash = sha256Hex(BLOCKED_TOKEN);

        Path blockedHashes = root.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + blockedHash + "\"]}", StandardCharsets.UTF_8);

        Path leakingFile = root.resolve("src/leaking.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, BLOCKED_TOKEN, StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--root", root.toString(),
                "--blocked-hashes", blockedHashes.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py must terminate within 60s");

        assertNotEquals(0, process.exitValue(),
                "audit_pr.py must refuse a leaking tree with a non-zero exit; output was:\n" + output);
    }

    static boolean auditScriptPresent() {
        return Files.isRegularFile(Path.of("scripts", "audit_pr.py"));
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
