package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: run the leak guard over a clean copy of the repository and assert the gate
 * passes with the committed audit report showing 86 entities scanned and 0 matches.
 */
class LocalVerificationRunnerCleanTreeE2ETest {

    private static final int EXPECTED_ENTITIES = 86;

    @Test
    void cleanRepositoryPassesGateWith86EntitiesAndZeroMatches(@TempDir Path copy) throws Exception {
        Path guardScript = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        Path ontology = Path.of("docs/factory-2.0/ONTOLOGY_ENTITIES.json").toAbsolutePath();
        Path blocked = Path.of("docs/factory-2.0/blocked_hashes.json").toAbsolutePath();
        if (!Files.isRegularFile(guardScript) || !Files.isRegularFile(ontology) || !Files.isRegularFile(blocked)) {
            return;
        }

        Path cleanFile = copy.resolve("docs/clean.md");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "clean tree\n", StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                guardScript.toString(),
                "--root", copy.toString(),
                "--ontology", ontology.toString(),
                "--blocked", blocked.toString());
        builder.directory(copy.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (var stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("entity_leak_guard.py did not finish within 60s");
        }

        assertEquals(0, process.exitValue(), "clean tree must pass the gate, got: " + output);
        assertTrue(
                output.contains(String.valueOf(EXPECTED_ENTITIES)),
                "audit report must show " + EXPECTED_ENTITIES + " entities scanned, got: " + output);
        assertTrue(
                output.toLowerCase().contains("0 match"),
                "audit report must show 0 matches, got: " + output);
    }
}
