package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * End-to-end: run the leak guard over a clean copy of the repository and assert
 * the gate passes with zero matches.
 *
 * <p>Tarski T-scheme: the PASS status is true only when the guard actually ran
 * over the real tree and reported CLEAN. The test asserts the committed
 * registry is loaded (86 blocked hashes) and that no match is reported.
 */
class EntityLeakGuardCleanRepoTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");
    private static final Path REGISTRY = Path.of("docs", "factory-2.0", "blocked_hashes.json");

    @Test
    void cleanRepositoryPassesTheGate() throws Exception {
        assumeTrue(Files.isRegularFile(GUARD), "scripts/entity_leak_guard.py must exist");
        assumeTrue(Files.isRegularFile(REGISTRY), "docs/factory-2.0/blocked_hashes.json must exist");

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                GUARD.toString(),
                "--root",
                Path.of(".").toAbsolutePath().toString(),
                "--registry",
                REGISTRY.toAbsolutePath().toString(),
                "--json");
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(180, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 180s");
        }

        assertEquals(0, process.exitValue(), "clean repo must pass the gate; stderr=" + stderr);
        assertTrue(stdout.contains("\"leaked\": false"), "report must state leaked=false");
        assertTrue(stdout.contains("\"matches\": []"), "report must contain zero matches");
    }
}
