package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive the PR audit entry point against a seeded leaking tree and assert
 * that the PR step is refused with a non-zero exit code.
 *
 * <p>The audit script is invoked as a real subprocess so the exit code is observed from an
 * actual run rather than a mock. If the audit entry point is not present in this checkout the
 * test is skipped rather than silently passing.
 */
class AuditPrLeakRefusalTest {

    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";
    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("audit_pr refuses a seeded leaking tree with a non-zero exit")
    void auditPrRefusesLeakingTree() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(AUDIT_SCRIPT)),
                "scripts/audit_pr.py not present in this checkout");
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)),
                "scripts/entity_leak_guard.py not present in this checkout");

        String blockedName = "ZetaQuasarProtocol";
        String blockedHash = sha256Hex(blockedName);

        Path fixtureRoot = tempDir.resolve("seeded-tree");
        Files.createDirectories(fixtureRoot.resolve("src"));
        Files.writeString(fixtureRoot.resolve("src/leaking-source.txt"),
                "leaked: " + blockedName + "\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("audit-report.json");

        List<String> command = List.of(
                "python3",
                repoRoot.resolve(AUDIT_SCRIPT).toString(),
                "--root", fixtureRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--report", report.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 60s");
        }

        assertNotEquals(0, process.exitValue(),
                "audit_pr must refuse a leaking tree; stdout=" + stdout + " stderr=" + stderr);
        assertTrue(Files.isRegularFile(report),
                "audit_pr must write a report when it refuses the PR step");
        String reportBody = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportBody.contains(blockedHash),
                "refusal report must name the offending hash");
        assertTrue(reportBody.contains("leaking-source.txt"),
                "refusal report must name the offending file path");
    }

    private static Path repositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve(GUARD_SCRIPT))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hashed);
    }
}
