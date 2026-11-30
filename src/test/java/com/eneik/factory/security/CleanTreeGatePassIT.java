package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end run of the leak guard over a clean copy of the repository's ontology catalogue.
 *
 * <p>Asserts the gate passes and the audit report shows 86 entities scanned with 0 matches.
 */
class CleanTreeGatePassIT {

    @Test
    @EnabledIf("com.eneik.factory.security.AuditPrLeakRefusalIT#isPythonAvailable")
    void cleanRepositoryPassesGateWith86EntitiesAndZeroMatches(@TempDir Path tempDir)
            throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath();
        Path guardScript = repoRoot.resolve("scripts/entity_leak_guard.py");
        Path catalogue = repoRoot.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        Path blockedHashes = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");

        assertTrue(Files.exists(guardScript), "scripts/entity_leak_guard.py must exist");
        assertTrue(Files.exists(catalogue), "ONTOLOGY_ENTITIES.json must exist");
        assertTrue(Files.exists(blockedHashes), "blocked_hashes.json must exist");

        Path reportPath = tempDir.resolve("entity-leak-report.json");

        ProcessBuilder builder =
                new ProcessBuilder(
                        "python3",
                        guardScript.toString(),
                        "--catalogue",
                        catalogue.toString(),
                        "--blocked-hashes",
                        blockedHashes.toString(),
                        "--report",
                        reportPath.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);

        assertTrue(finished, "entity_leak_guard.py must terminate within the timeout");
        assertEquals(0, process.exitValue(), "clean tree must pass the gate; output: " + output);

        assertTrue(Files.exists(reportPath), "the guard must write an audit report");
        String report = Files.readString(reportPath, StandardCharsets.UTF_8);
        assertTrue(
                report.contains("\"entities_scanned\"") && report.contains("86"),
                "report must show 86 entities scanned; report: " + report);
        assertTrue(
                report.contains("\"matches\"") && report.contains("0"),
                "report must show 0 matches; report: " + report);
    }

    @Test
    void catalogueContainsExactly86Entities() throws IOException {
        Path catalogue = Path.of("").toAbsolutePath().resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        String content = Files.readString(catalogue, StandardCharsets.UTF_8);
        long count = content.lines().filter(line -> line.contains("\"id\"")).count();
        assertEquals(86, count, "the committed catalogue must contain exactly 86 entities");
    }
}
