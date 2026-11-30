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
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive the real leak guard against a seeded leaking tree and require the PR step
 * to be refused with a non-zero exit code.
 *
 * <p>This is deliberately an out-of-process run of the shipped script, not a mock. A mocked gate
 * that reports success proves nothing about the gate (Tarski: the PASS status is true only when the
 * real condition holds).
 */
class AuditPrLeakGateIntegrationTest {

    private static final String SEEDED_TOKEN = "seeded-leak-token-for-integration";

    private static final Path GUARD_SCRIPT = Path.of("scripts", "entity_leak_guard.py");

    @Test
    @DisplayName("seeded leaking tree is refused with a non-zero exit code")
    void seededLeakingTreeIsRefused(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script not present");

        String blockedHash = sha256Hex(SEEDED_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path seededTree = tempDir.resolve("seeded");
        Files.createDirectories(seededTree.resolve("src"));
        Files.writeString(
                seededTree.resolve("src").resolve("leak.md"),
                "documentation mentioning " + SEEDED_TOKEN,
                StandardCharsets.UTF_8);

        Path reportPath = tempDir.resolve("audit-report.json");
        int exitCode = runGuard(seededTree, blockedHashes, reportPath);

        assertNotEquals(0, exitCode, "PR step must be refused when the tree leaks a blocked token");
        assertTrue(Files.isRegularFile(reportPath), "a refusal must leave an audit report behind");
        String report = Files.readString(reportPath, StandardCharsets.UTF_8);
        assertTrue(report.contains(blockedHash), "report must name the offending hash");
        assertTrue(report.contains("leak.md"), "report must name the offending file path");
    }

    private static int runGuard(Path tree, Path blockedHashes, Path reportPath)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--report");
        command.add(reportPath.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard script did not finish within 120s");
        }
        try (Stream<String> lines = process.inputReader().lines()) {
            lines.forEach(line -> { });
        }
        return process.exitValue();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
