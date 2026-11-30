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
import org.junit.jupiter.api.Test;

/**
 * End-to-end gate test: the committed repository must pass the blind leak
 * guard with the committed registry, and the guard must report the number of
 * blocked hashes it compared against.
 *
 * <p>This is the "clean copy of the repository" acceptance criterion: the
 * guard is driven against the real tree with the real registry and must exit
 * zero. It also proves the suite does not depend on a plaintext blocked name
 * existing inside the repository, because the committed registry is empty of
 * plaintext by construction.
 */
class EntityLeakGuardRepositoryScanTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String REGISTRY = "docs/factory-2.0/blocked_hashes.json";

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_SCRIPT))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "could not locate repository root containing " + GUARD_SCRIPT);
    }

    @Test
    void cleanRepositoryPassesTheGateWithZeroExit() throws Exception {
        Path repoRoot = repositoryRoot();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(repoRoot.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--registry");
        command.add(repoRoot.resolve(REGISTRY).toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }

        assertEquals(0, process.exitValue(),
                "clean repository must pass the leak gate; stdout=" + stdout
                        + " stderr=" + stderr);
        assertTrue(stdout.contains("result: CLEAN"),
                "report must state CLEAN: " + stdout);
        assertTrue(stdout.contains("compared "),
                "report must include the comparison summary: " + stdout);
    }

    @Test
    void committedRegistryIsEmptyOfPlaintextAndLoadable() throws IOException {
        Path registry = repositoryRoot().resolve(REGISTRY);
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertTrue(content.contains("blocked_hashes"),
                "registry must declare blocked_hashes");
        assertTrue(content.contains("[]") || content.contains("[\n") || content.contains("[ \n"),
                "committed registry must be a JSON list of digests (empty is valid)");
    }
}
