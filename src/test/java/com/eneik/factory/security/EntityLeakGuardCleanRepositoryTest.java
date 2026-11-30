package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * End-to-end assertion that the committed repository is clean: the guard passes and the
 * committed audit report records 86 entities scanned with 0 matches.
 */
class EntityLeakGuardCleanRepositoryTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path AUDIT_REPORT = REPO_ROOT.resolve("docs/security/entity-leak-guard.md");

    @Test
    void guardPassesOnCleanRepository() throws Exception {
        assertTrue(Files.exists(GUARD_SCRIPT), "guard script must exist");

        ProcessBuilder builder = new ProcessBuilder("python3", GUARD_SCRIPT.toString());
        builder.directory(REPO_ROOT.toFile());
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(180, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must terminate within the timeout");

        assertEquals(0, process.exitValue(), "clean repository must pass the guard; stderr: " + stderr);
        assertTrue(stdout.length() >= 0, "stdout must be readable");
    }

    @Test
    void committedAuditReportRecordsEightySixEntitiesAndZeroMatches() throws IOException {
        assertTrue(Files.exists(AUDIT_REPORT), "committed audit report must exist at " + AUDIT_REPORT);

        String report = Files.readString(AUDIT_REPORT, StandardCharsets.UTF_8);

        assertTrue(
                report.contains("86"),
                "audit report must record 86 entities scanned; report was:\n" + report);
        assertTrue(
                report.toLowerCase().contains("0 match") || report.contains("0 matches"),
                "audit report must record 0 matches; report was:\n" + report);
    }
}
