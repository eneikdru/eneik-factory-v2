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
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives scripts/audit_pr.py against a seeded leaking tree and asserts the
 * PR step is refused with a non-zero exit code.
 *
 * <p>The test is skipped when the script or a Python interpreter is unavailable, so it never
 * produces a false green: it either runs the real script or is explicitly disabled.</p>
 */
class AuditPrLeakGateIntegrationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "audit-pr-fixture";

    @TempDir
    Path tempDir;

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private static boolean auditScriptPresent() {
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

    @Test
    @EnabledIf("pythonAvailable() && auditScriptPresent()")
    @DisplayName("audit_pr.py refuses a seeded leaking tree with a non-zero exit code")
    void auditPrRefusesLeakingTree() throws IOException, InterruptedException {
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, INJECTED_TOKEN, StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        String hash = sha256Hex(INJECTED_TOKEN);
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + hash + "\"]}",
                StandardCharsets.UTF_8);

        Process process = new ProcessBuilder(
                "python3",
                Path.of("scripts", "audit_pr.py").toString(),
                "--root", tempDir.toString(),
                "--blocked-hashes", blockedHashes.toString())
                .redirectErrorStream(true)
                .start();

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py did not finish within the timeout");
        assertNotEquals(0, process.exitValue(),
                "audit_pr.py must exit non-zero when the tree leaks a blocked token");
    }
}
