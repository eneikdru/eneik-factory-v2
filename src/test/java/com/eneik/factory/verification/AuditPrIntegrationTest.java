package com.eneik.factory.verification;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree and
 * asserts the PR step is refused with a non-zero exit code.
 */
class AuditPrIntegrationTest {

    private static final String BLOCKED_PLAINTEXT = "forbidden-entity-name";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void auditPrRefusesSeededLeakingTree(@TempDir Path tmp) throws IOException, InterruptedException {
        Path repoRoot = Files.createDirectories(tmp.resolve("repo"));
        Path scripts = Files.createDirectories(repoRoot.resolve("scripts"));
        Path docs = Files.createDirectories(repoRoot.resolve("docs/factory-2.0"));

        Path guardSource = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        Path auditSource = Path.of("scripts/audit_pr.py").toAbsolutePath();
        Files.copy(guardSource, scripts.resolve("entity_leak_guard.py"));
        Files.copy(auditSource, scripts.resolve("audit_pr.py"));

        String hash = sha256Hex(BLOCKED_PLAINTEXT);
        Files.writeString(docs.resolve("blocked_hashes.json"),
                "{\"blocked\": [\"" + hash + "\"]}\n", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(repoRoot.resolve("tree"));
        Files.writeString(tree.resolve("leaking.txt"),
                "contains " + BLOCKED_PLAINTEXT + " here\n", StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", scripts.resolve("audit_pr.py").toString(),
                "--repo-root", repoRoot.toString(),
                "--scan-root", tree.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertNotEquals(0, exit, "audit_pr must refuse a leaking tree; output=" + output);
        assertTrue(output.contains("REFUSED"), "audit_pr must report refusal; output=" + output);
    }

    @Test
    void auditPrAllowsCleanTree(@TempDir Path tmp) throws IOException, InterruptedException {
        Path repoRoot = Files.createDirectories(tmp.resolve("repo"));
        Path scripts = Files.createDirectories(repoRoot.resolve("scripts"));
        Path docs = Files.createDirectories(repoRoot.resolve("docs/factory-2.0"));

        Files.copy(Path.of("scripts/entity_leak_guard.py").toAbsolutePath(),
                scripts.resolve("entity_leak_guard.py"));
        Files.copy(Path.of("scripts/audit_pr.py").toAbsolutePath(),
                scripts.resolve("audit_pr.py"));

        String hash = sha256Hex(BLOCKED_PLAINTEXT);
        Files.writeString(docs.resolve("blocked_hashes.json"),
                "{\"blocked\": [\"" + hash + "\"]}\n", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(repoRoot.resolve("tree"));
        Files.writeString(tree.resolve("clean.txt"), "clean content\n", StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", scripts.resolve("audit_pr.py").toString(),
                "--repo-root", repoRoot.toString(),
                "--scan-root", tree.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertEquals(0, exit, "audit_pr must allow a clean tree; output=" + output);
    }
}
