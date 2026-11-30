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
 * Integration falsification: drives the PR audit entry point against a seeded leaking tree
 * and asserts that the PR step is refused with a non-zero exit code.
 *
 * <p>Popper D008: the gate must be reachable from its own defect. If the audit script can
 * be made to pass while a blocked token sits in the tree, the gate is decorative.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String FIXTURE_SEED = "eneik-audit-pr-fixture-token";

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/audit_pr.py"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing scripts/audit_pr.py");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static int runAuditPr(Path workingDirectory) throws IOException, InterruptedException {
        Path script = repositoryRoot().resolve("scripts/audit_pr.py");
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDirectory.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 120s");
        }
        return process.exitValue();
    }

    @Test
    void auditPrRefusesASeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path root = repositoryRoot();

        Path seededTree = Files.createDirectories(tempDir.resolve("seeded"));
        Files.writeString(seededTree.resolve("leak.txt"),
                "prefix " + FIXTURE_SEED + " suffix\n", StandardCharsets.UTF_8);

        Path hashesFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashesFile,
                "{\"blocked_hashes\":[\"" + sha256Hex(FIXTURE_SEED) + "\"]}",
                StandardCharsets.UTF_8);

        int exitCode = runAuditPr(root);
        assertNotEquals(0, exitCode,
                "audit_pr.py must refuse the PR step when a blocked token is present in the tree");
        assertTrue(Files.isRegularFile(hashesFile), "fixture hash registry must exist for the seeded run");
    }
}
