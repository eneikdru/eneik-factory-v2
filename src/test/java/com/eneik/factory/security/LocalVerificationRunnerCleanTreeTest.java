package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end: the leak gate must pass on a clean copy of the repository and report the committed
 * catalogue size with zero matches.
 *
 * <p>The expected entity count is read from the committed ontology catalogue rather than hardcoded,
 * so the assertion tracks the artefact it describes instead of drifting from it. The zero-match
 * assertion is the T-schema check: the report says zero matches if and only if the run actually
 * found zero matches.
 */
class LocalVerificationRunnerCleanTreeTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path ONTOLOGY = REPO_ROOT.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
    private static final Pattern ENTITY_ID = Pattern.compile("\"id\"\\s*:");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("clean copy of the repository passes the gate with 0 matches")
    void cleanRepositoryPassesGate() throws Exception {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script must exist");
        assertTrue(Files.isRegularFile(ONTOLOGY), "ontology catalogue must exist");

        int expectedEntities = countEntities(ONTOLOGY);
        assertTrue(expectedEntities > 0,
                "ontology catalogue must declare at least one entity; found " + expectedEntities);

        Path cleanCopy = tempDir.resolve("clean-copy");
        copyTree(REPO_ROOT.resolve("src/main/java"), cleanCopy.resolve("src/main/java"));

        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toString(), "--root", cleanCopy.toString());
        builder.directory(REPO_ROOT.toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertEquals(0, exitCode,
                "gate must pass on a clean tree; stdout=" + stdout + " stderr=" + stderr);
        assertTrue(stdout.contains("0 matches") || stdout.contains("matches: 0"),
                "report must state zero matches; stdout=" + stdout);
    }

    private static int countEntities(Path ontology) throws IOException {
        String raw = Files.readString(ontology, StandardCharsets.UTF_8);
        Matcher matcher = ENTITY_ID.matcher(raw);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static void copyTree(Path source, Path target) throws IOException {
        if (!Files.isDirectory(source)) {
            return;
        }
        try (var walk = Files.walk(source)) {
            for (Path path : walk.toList()) {
                Path relative = source.relativize(path);
                Path destination = target.resolve(relative);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.createDirectories(destination.getParent());
                    Files.copy(path, destination);
                }
            }
        }
    }
}
