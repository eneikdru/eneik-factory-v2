package com.eneik.qa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives scripts/audit_pr.py against a seeded leaking tree.
 *
 * <p>When the tree contains a blocked hash token, the PR step must be refused and
 * the process exit code must be non-zero. The blocked token is derived at test time
 * from a synthetic name so no plaintext blocked name is committed to the repository.
 */
class AuditPrLeakingTreeIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTree() throws Exception {
        Path repoRoot = locateRepoRoot();
        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        assumeTrue(Files.exists(auditScript), "scripts/audit_pr.py not present in this checkout");

        String syntheticName = "synthetic-leak-" + System.nanoTime();
        String blockedHash = sha256Hex(syntheticName);

        Path seededTree = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededTree);
        Files.writeString(
                seededTree.resolve("leaking.txt"),
                "token: " + blockedHash + "\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                auditScript.toString(),
                "--root",
                seededTree.toString(),
                "--blocked-hashes",
                blockedHashes.toString());
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);

        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py must terminate within the timeout");

        int exitCode = process.exitValue();
        assertNotEquals(0, exitCode, "PR step must be refused on a leaking tree; output:\n" + output);
        assertTrue(
                output.contains(blockedHash) || output.toLowerCase(Locale.ROOT).contains("leak"),
                "audit output must identify the leak; output:\n" + output);
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.exists(current.resolve("pom.xml")) && Files.isDirectory(current.resolve("scripts"))) {
                return current;
            }
            current = current.getParent();
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
