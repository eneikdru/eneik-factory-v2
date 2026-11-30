package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives {@code scripts/audit_pr.py} against a seeded leaking tree.
 *
 * <p>The seeded tree is built inside a JUnit {@link TempDir}. The blocked token is generated at
 * test time and only its SHA-256 hash is written to the fixture, so no plaintext blocked name is
 * committed to the repository. When the audit runs against the leaking tree the PR step must be
 * refused and the process exit code must be non-zero.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String INJECTED_TOKEN = "injected-blocked-token-" + "audit-pr-fixture";

    @Test
    void auditPrRefusesSeededLeakingTreeWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepositoryRoot();
        assumeTrue(repoRoot != null, "repository root with scripts/audit_pr.py not found");

        Path auditScript = repoRoot.resolve("scripts").resolve("audit_pr.py");
        assumeTrue(Files.isRegularFile(auditScript), "scripts/audit_pr.py is not present in this checkout");

        Path seededTree = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededTree.resolve("docs"));
        Path leakingFile = seededTree.resolve("docs").resolve("leaking-note.md");
        Files.writeString(leakingFile, "harmless preamble\n" + INJECTED_TOKEN + "\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\n  \"blocked_hashes\": [\n    \"" + sha256Hex(INJECTED_TOKEN) + "\"\n  ]\n}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runAudit(auditScript, seededTree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "audit_pr.py must refuse a leaking tree with a non-zero exit");
        String combined = result.stdout() + result.stderr();
        assertTrue(
                combined.contains(sha256Hex(INJECTED_TOKEN)) || combined.toLowerCase().contains("leak"),
                "audit output must name the offending hash or report a leak; got: " + combined);
        assertTrue(
                !combined.contains(INJECTED_TOKEN),
                "audit output must never echo the plaintext blocked token");
    }

    @Test
    void auditPrPassesCleanSeededTree(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepositoryRoot();
        assumeTrue(repoRoot != null, "repository root with scripts/audit_pr.py not found");

        Path auditScript = repoRoot.resolve("scripts").resolve("audit_pr.py");
        assumeTrue(Files.isRegularFile(auditScript), "scripts/audit_pr.py is not present in this checkout");

        Path seededTree = tempDir.resolve("clean-tree");
        Files.createDirectories(seededTree.resolve("docs"));
        Files.writeString(
                seededTree.resolve("docs").resolve("clean-note.md"),
                "nothing sensitive here\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\n  \"blocked_hashes\": [\n    \"" + sha256Hex(INJECTED_TOKEN) + "\"\n  ]\n}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runAudit(auditScript, seededTree, blockedHashes);

        assertEquals(0, result.exitCode(), "audit_pr.py must pass a clean tree; got: " + result.stdout() + result.stderr());
    }

    private static ProcessResult runAudit(Path auditScript, Path tree, Path blockedHashes) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                auditScript.toString(),
                "--root",
                tree.toString(),
                "--blocked-hashes",
                blockedHashes.toString());
        builder.directory(tree.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 120 seconds");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateRepositoryRoot() {
        Path current = Paths.get("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts").resolve("audit_pr.py"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
