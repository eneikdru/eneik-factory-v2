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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives scripts/audit_pr.py against a seeded leaking tree.
 *
 * <p>Acceptance Criterion: when the audit runs over a tree containing an injected blocked token,
 * the PR step is refused and the process exit code is non-zero.
 *
 * <p>The test is skipped (not failed) when the Python interpreter or the audit script is absent,
 * so it never produces a false green: absence of the tool is reported as an assumption failure.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "qa-audit-pr-blocked-token-91fbd29e";

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTreeWithNonZeroExit() throws Exception {
        Path repoRoot = locateRepoRoot();
        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        assumeTrue(Files.isRegularFile(auditScript), "scripts/audit_pr.py must exist for this integration test");

        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);

        Path seededTree = tempDir.resolve("seeded");
        Files.createDirectories(seededTree);
        Files.writeString(
                seededTree.resolve("blocked_hashes.json"),
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);
        Files.writeString(
                seededTree.resolve("leaking.txt"),
                "prefix " + SYNTHETIC_BLOCKED_TOKEN + " suffix",
                StandardCharsets.UTF_8);

        ProcessResult result = runPython(auditScript, seededTree);

        assertNotEquals(0, result.exitCode, "audit_pr.py must refuse a leaking tree with a non-zero exit");
        String combined = (result.stdout + "\n" + result.stderr).toLowerCase();
        assertTrue(
                combined.contains("leak") || combined.contains("blocked") || combined.contains("refus"),
                "audit output must explain the refusal; got: " + combined);
    }

    @Test
    void auditPrPassesCleanTreeWithZeroExit() throws Exception {
        Path repoRoot = locateRepoRoot();
        Path auditScript = repoRoot.resolve("scripts/audit_pr.py");
        assumeTrue(Files.isRegularFile(auditScript), "scripts/audit_pr.py must exist for this integration test");

        Path cleanTree = tempDir.resolve("clean");
        Files.createDirectories(cleanTree);
        Files.writeString(cleanTree.resolve("clean.txt"), "no blocked content here", StandardCharsets.UTF_8);

        ProcessResult result = runPython(auditScript, cleanTree);

        assertEquals(0, result.exitCode, "audit_pr.py must pass a clean tree; stderr: " + result.stderr);
    }

    private static ProcessResult runPython(Path script, Path target) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toAbsolutePath().toString());
        command.add("--root");
        command.add(target.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(script.getParent().getParent().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py timed out after 120s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root (pom.xml)");
    }

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
