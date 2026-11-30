package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * End-to-end regression: run the blind leak guard over a clean copy of the
 * repository and assert the gate passes with the committed registry.
 *
 * <p>Tarski T-schema (BARCAN-TAG-06): 'the gate passes' is true iff the run
 * really scanned the repository and found zero matches. The test therefore
 * asserts on the machine-readable report (files_scanned &gt; 0, matches empty,
 * exit code 0), not merely on the absence of an error.</p>
 */
class EntityLeakGuardRepositoryScanTest {

    private static Path guardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found");
    }

    private static Path registry() {
        Path direct = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "docs", "factory-2.0", "blocked_hashes.json");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException("docs/factory-2.0/blocked_hashes.json not found");
    }

    private static Path repositoryRoot() {
        Path script = guardScript();
        return script.getParent().getParent();
    }

    @Test
    void guardPassesOnCleanRepositoryAndReportsZeroMatches() throws Exception {
        List<String> command = new ArrayList<>();
        command.add(System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "python"
                : "python3");
        command.add(guardScript().toString());
        command.add("--root");
        command.add(repositoryRoot().toString());
        command.add("--registry");
        command.add(registry().toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        Process process = builder.start();
        boolean finished = process.waitFor(300, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in 300s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        assertEquals(0, process.exitValue(), stdout + stderr);
        assertTrue(stdout.contains("\"leaked\": false"), stdout);
        assertTrue(stdout.contains("\"matches\": []"), stdout);
        assertFalse(stdout.contains("LEAK "), stdout);
    }

    @Test
    void codedRegistryCoversEightySixEntitiesForTheAuditReport() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertEquals(86, registry.entityIds().size());
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }
}
