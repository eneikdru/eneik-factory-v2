package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: runs the leak guard over a clean copy of the repository's ontology catalogue
 * and asserts the gate passes with 86 entities scanned and 0 matches.
 *
 * <p>The clean copy is assembled at runtime from the committed catalogue files into a temporary
 * directory, so the test never mutates the working tree and never depends on a plaintext blocked
 * name existing inside the repository.
 */
class LocalVerificationRunnerLeakGateE2ETest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String ONTOLOGY_CATALOGUE = "docs/factory-2.0/ONTOLOGY_ENTITIES.json";
    private static final String BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json";
    private static final int EXPECTED_ENTITY_COUNT = 86;

    private static final Pattern ENTITIES_SCANNED =
            Pattern.compile("\"entities_scanned\"\\s*:\\s*(\\d+)");
    private static final Pattern MATCHES =
            Pattern.compile("\"matches\"\\s*:\\s*(\\d+)");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("clean repository copy passes the gate with 86 entities and 0 matches")
    void cleanRepositoryPassesGate() throws Exception {
        Path cleanRoot = tempDir.resolve("clean-repo");
        Path ontologyDir = cleanRoot.resolve("docs/factory-2.0");
        Files.createDirectories(ontologyDir);

        Path sourceCatalogue = Path.of(ONTOLOGY_CATALOGUE);
        Path sourceBlocked = Path.of(BLOCKED_HASHES);
        assertTrue(Files.exists(sourceCatalogue), "missing committed catalogue: " + ONTOLOGY_CATALOGUE);
        assertTrue(Files.exists(sourceBlocked), "missing committed catalogue: " + BLOCKED_HASHES);

        Files.copy(sourceCatalogue, ontologyDir.resolve("ONTOLOGY_ENTITIES.json"));
        Files.copy(sourceBlocked, ontologyDir.resolve("blocked_hashes.json"));

        Path report = tempDir.resolve("clean-report.json");
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(cleanRoot.toString());
        command.add("--blocked-hashes");
        command.add(ontologyDir.resolve("blocked_hashes.json").toString());
        command.add("--report");
        command.add(report.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(180, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 180s");
        }

        assertEquals(0, process.exitValue(),
                "gate must pass on a clean repository copy; output was:\n" + output);
        assertTrue(Files.exists(report), "gate must write an audit report on a clean run");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        Matcher scanned = ENTITIES_SCANNED.matcher(reportText);
        Matcher matches = MATCHES.matcher(reportText);
        assertTrue(scanned.find(), "report must record entities_scanned; report was:\n" + reportText);
        assertTrue(matches.find(), "report must record matches; report was:\n" + reportText);
        assertEquals(EXPECTED_ENTITY_COUNT, Integer.parseInt(scanned.group(1)),
                "clean run must scan exactly " + EXPECTED_ENTITY_COUNT + " entities");
        assertEquals(0, Integer.parseInt(matches.group(1)),
                "clean run must record zero matches");
    }
}
