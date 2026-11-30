package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive scripts/audit_pr.py against a seeded leaking tree and assert the PR step
 * is refused with a non-zero exit code.
 *
 * <p>The seeded tree contains a synthetic token whose hash is registered as blocked at test time.
 * No plaintext blocked name is committed to the repository.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "audit-pr-seeded-leak-2b8e41";

    @Test
    @DisplayName("audit_pr.py refuses a seeded leaking tree with a non-zero exit")
    void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        Assumptions.assumeTrue(
                Files.isRegularFile(auditScript),
                "scripts/audit_pr.py not present in this branch; leak-gate wiring is a separate slice");

        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);

        Path seededRoot = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededRoot.resolve("src"));
        Files.writeString(
                seededRoot.resolve("src/leaking.txt"),
                "seeded leak: " + SYNTHETIC_BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                auditScript.toString(),
                "--root",
                seededRoot.toString(),
                "--blocked-hashes",
                blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
            output = lines.collect(Collectors.joining("\n"));
        }
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 120s");
        }

        assertNotEquals(
                0,
                process.exitValue(),
                "audit_pr.py must refuse the PR step on a leaking tree; output was:\n" + output);
        assertTrue(
                output.toLowerCase(java.util.Locale.ROOT).contains("leak")
                        || output.contains(blockedHash),
                "refusal output must reference the leak or the matched hash; output was:\n" + output);
    }

    private static Path locateRepoRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6 && candidate != null; i++) {
            if (Files.isRegularFile(candidate.resolve("pom.xml"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
