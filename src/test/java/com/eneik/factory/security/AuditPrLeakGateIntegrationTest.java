package com.eneik.factory.security;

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
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive the real {@code scripts/audit_pr.py} against a seeded leaking tree and
 * assert that the PR step is refused with a non-zero exit code.
 *
 * <p>This is the falsification counterpart to the clean-tree end-to-end test. If the audit script
 * is ever wired up in a way that swallows the guard's exit code, this test fails.
 */
class AuditPrLeakGateIntegrationTest {

    private static final long FIXED_SEED = 20261129L;
    private static final long TIMEOUT_SECONDS = 120L;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("audit_pr.py refuses a seeded leaking tree with a non-zero exit code")
    void auditPrRefusesSeededLeakingTree() throws Exception {
        Path repoRoot = locateRepositoryRoot();
        assumeTrue(repoRoot != null, "repository root with scripts/audit_pr.py not found");

        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        assumeTrue(
                Files.isRegularFile(auditScript),
                "scripts/audit_pr.py is not present on this branch; integration gate skipped");

        String blockedToken = deterministicToken(FIXED_SEED, "integration-blocked");
        String blockedHash = sha256Hex(blockedToken);

        Path seededTree = tempDir.resolve("seeded-tree");
        Path leakingFile = seededTree.resolve("src/main/resources/injected-leak.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, blockedToken + "\n", StandardCharsets.UTF_8);

        Path blockedHashesFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashesFile,
                "{\"hashes\":[\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runAudit(auditScript, seededTree, blockedHashesFile);

        assertNotEquals(
                0,
                result.exitCode(),
                "audit_pr.py must refuse a leaking tree; stdout="
                        + result.stdout()
                        + " stderr="
                        + result.stderr());
        assertTrue(
                result.combinedOutput().contains(blockedHash),
                "refusal output must name the matched hash; output=" + result.combinedOutput());
        assertTrue(
                !result.combinedOutput().contains(blockedToken),
                "refusal output must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("audit_pr.py accepts a clean tree with exit code zero")
    void auditPrAcceptsCleanTree() throws Exception {
        Path repoRoot = locateRepositoryRoot();
        assumeTrue(repoRoot != null, "repository root with scripts/audit_pr.py not found");

        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        assumeTrue(
                Files.isRegularFile(auditScript),
                "scripts/audit_pr.py is not present on this branch; integration gate skipped");

        Path cleanTree = tempDir.resolve("clean-tree");
        Path cleanFile = cleanTree.resolve("src/main/resources/clean.txt");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "no leaks here\n", StandardCharsets.UTF_8);

        String blockedToken = deterministicToken(FIXED_SEED, "integration-blocked");
        Path blockedHashesFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashesFile,
                "{\"hashes\":[\"" + sha256Hex(blockedToken) + "\"]}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runAudit(auditScript, cleanTree, blockedHashesFile);

        assertEquals(
                0,
                result.exitCode(),
                "audit_pr.py must accept a clean tree; stdout="
                        + result.stdout()
                        + " stderr="
                        + result.stderr());
    }

    // ------------------------------------------------------------------

    private record ProcessResult(int exitCode, String stdout, String stderr) {
        String combinedOutput() {
            return stdout + "\n" + stderr;
        }
    }

    private static ProcessResult runAudit(Path auditScript, Path tree, Path blockedHashesFile)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                auditScript.toAbsolutePath().toString(),
                "--root",
                tree.toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashesFile.toAbsolutePath().toString());
        builder.directory(tree.toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException(
                    "audit_pr.py did not finish within " + TIMEOUT_SECONDS + "s");
        }

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateRepositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("scripts"))
                    && Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static String deterministicToken(long seed, String label) {
        Random random = new Random(seed ^ label.hashCode());
        StringBuilder builder = new StringBuilder("tok_");
        for (int i = 0; i < 24; i++) {
            builder.append((char) ('a' + random.nextInt(26)));
        }
        return builder.toString();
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
            throw new IllegalStateException("SHA-256 must be available on every JVM", e);
        }
    }
}
