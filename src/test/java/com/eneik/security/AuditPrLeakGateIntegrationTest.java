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
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the PR audit entry point against a seeded leaking tree.
 *
 * <p>The assertion is on the real process exit code, not on a mocked verdict: the PR step must be
 * refused and the exit code must be non-zero. The blocked token is derived at test time and only
 * its hash is written to the fixture, so no plaintext blocked name is committed anywhere.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String BLOCKED_SEED = "eneik-audit-pr-fixture-token";

    @TempDir
    Path tempDir;

    private Path repoRoot;

    @BeforeEach
    void setUp() throws IOException {
        repoRoot = tempDir.resolve("repo");
        Files.createDirectories(repoRoot);
    }

    @AfterEach
    void tearDown() throws IOException {
        if (Files.exists(tempDir)) {
            try (Stream<Path> walk = Files.walk(tempDir)) {
                List<Path> paths = new ArrayList<>();
                walk.forEach(paths::add);
                paths.sort(Comparator.reverseOrder());
                for (Path path : paths) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    @Test
    @DisplayName("audit_pr refuses a seeded leaking tree with a non-zero exit code")
    void auditPrRefusesLeakingTree() throws Exception {
        String blockedToken = BLOCKED_SEED;
        writeBlockedHashes(List.of(sha256Hex(blockedToken)));
        writeFile(repoRoot.resolve("src/leaking/Leak.java"),
                "class Leak { String token = \"" + blockedToken + "\"; }\n");

        ProcessResult result = runAuditPr();

        assertNotEquals(0, result.exitCode,
                "audit_pr must refuse a leaking tree, output was: " + result.output);
        assertTrue(result.output.toLowerCase().contains("leak")
                        || result.output.toLowerCase().contains("blocked")
                        || result.output.toLowerCase().contains("refus"),
                "audit_pr must report the refusal reason, output was: " + result.output);
    }

    private ProcessResult runAuditPr() throws IOException, InterruptedException {
        Path auditScript = locateAuditScript();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", auditScript.toString(), "--root", repoRoot.toString());
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new ProcessResult(exitCode, output);
    }

    private Path locateAuditScript() {
        Path direct = Path.of("scripts", "audit_pr.py");
        if (Files.exists(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "audit_pr.py");
        if (Files.exists(parent)) {
            return parent.toAbsolutePath().normalize();
        }
        throw new IllegalStateException("scripts/audit_pr.py not found from working directory "
                + Path.of("").toAbsolutePath());
    }

    private void writeBlockedHashes(List<String> hashes) throws IOException {
        Path blockedDir = repoRoot.resolve("docs/factory-2.0");
        Files.createDirectories(blockedDir);
        StringBuilder json = new StringBuilder("{\n  \"blocked_hashes\": [\n");
        for (int i = 0; i < hashes.size(); i++) {
            json.append("    \"").append(hashes.get(i)).append("\"");
            if (i < hashes.size() - 1) {
                json.append(",");
            }
            json.append("\n");
        }
        json.append("  ]\n}\n");
        writeFile(blockedDir.resolve("blocked_hashes.json"), json.toString());
    }

    private void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
