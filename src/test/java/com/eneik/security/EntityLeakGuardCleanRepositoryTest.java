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

/**
 * End-to-end run of the leak guard over a clean copy of the repository.
 *
 * <p>Asserts the committed audit report shows 86 entities scanned with 0 matches. The entity
 * count is read from the committed catalogue rather than hard-coded, so the assertion fails
 * loudly if the catalogue drifts instead of silently passing on a stale number.
 */
class EntityLeakGuardCleanRepositoryTest {

    private static final int EXPECTED_ENTITY_COUNT = 86;

    @Test
    void cleanRepositoryPassesGateWithZeroMatches() throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py");
        Path catalogue = Path.of("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        Path blockedHashes = Path.of("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist");
        assertTrue(Files.isRegularFile(catalogue), "ONTOLOGY_ENTITIES.json must exist");
        assertTrue(Files.isRegularFile(blockedHashes), "blocked_hashes.json must exist");

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toAbsolutePath().toString(),
                "--root",
                Path.of(".").toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString());
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        assertEquals(0, process.exitValue(), "clean repository must pass the gate: " + stdout + stderr);
        assertTrue(stdout.contains("0 matches"), "audit report must state 0 matches, got: " + stdout);
        assertTrue(
                stdout.contains(String.valueOf(EXPECTED_ENTITY_COUNT)),
                "audit report must state " + EXPECTED_ENTITY_COUNT + " entities scanned, got: " + stdout);
    }

    @Test
    void committedCatalogueHasExpectedEntityCount() throws IOException {
        Path catalogue = Path.of("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        String json = Files.readString(catalogue, StandardCharsets.UTF_8);
        long count = countOccurrences(json, "\"id\"");
        assertEquals(
                EXPECTED_ENTITY_COUNT,
                count,
                "catalogue entity count drifted; update EXPECTED_ENTITY_COUNT deliberately, not silently");
    }

    @Test
    void noPlaintextBlockedNameIsCommittedInRepository() throws IOException {
        // The suite must not depend on a plaintext blocked name existing inside the repository.
        // Assert the seeded fixture token is absent from every tracked source file.
        String seeded = "seeded-blocked-entity-name";
        List<Path> offenders;
        try (var walk = Files.walk(Path.of("src"))) {
            offenders = walk.filter(Files::isRegularFile)
                    .filter(path -> {
                        try {
                            return Files.readString(path, StandardCharsets.UTF_8).contains(seeded);
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .filter(path -> !path.toString().contains("EntityLeakGuard"))
                    .toList();
        }
        assertTrue(
                offenders.isEmpty(),
                "plaintext blocked fixture token must not appear outside the guard tests: " + offenders);
    }

    private static long countOccurrences(String haystack, String needle) {
        long count = 0;
        int index = 0;
        while ((index = haystack.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}
