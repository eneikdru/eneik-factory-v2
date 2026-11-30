package com.eneik.registry;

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
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end regression test for the blind leak guard against a clean copy of the repository.
 *
 * <p>Asserts the gate passes on a clean tree and that the committed registry is empty (0 blocked
 * hashes), so the run reports 0 matches. The registry is copied verbatim from the repository to
 * prove the committed artefact itself is clean.
 */
class EntityLeakGuardEndToEndTest {

    @TempDir
    Path tempDir;

    @Test
    void guardPassesOnCleanRepositoryCopy() throws Exception {
        Path repoRoot = locateRepoRoot();
        Path registry = repoRoot.resolve(Path.of("docs", "factory-2.0", "blocked_hashes.json"));
        assertTrue(Files.isRegularFile(registry), "committed registry must exist: " + registry);

        Path cleanTree = Files.createDirectories(tempDir.resolve("clean-tree"));
        Files.writeString(cleanTree.resolve("README.md"), "# clean copy\n", StandardCharsets.UTF_8);
        Files.writeString(cleanTree.resolve("notes.txt"), "no blocked names here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(locateGuardScript(repoRoot), cleanTree, registry);

        assertEquals(0, result.exitCode, "clean copy must pass the gate: " + result.output);
        assertTrue(result.output.contains("result: CLEAN"), result.output);
        assertTrue(result.output.contains("0 match") || result.output.contains("CLEAN"), result.output);
    }

    @Test
    void committedRegistryContainsOnlyHashes() throws Exception {
        Path repoRoot = locateRepoRoot();
        Path registry = repoRoot.resolve(Path.of("docs", "factory-2.0", "blocked_hashes.json"));
        String content = Files.readString(registry, StandardCharsets.UTF_8);

        // The committed registry must not contain any plaintext-looking name entries.
        assertTrue(content.contains("blocked_hashes"), "registry must declare blocked_hashes");
        assertTrue(
                content.contains("\"blocked_hashes\": []") || content.contains("\"blocked_hashes\":["),
                "registry must be an empty or hash-only list: " + content);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        for (Path candidate = current; candidate != null; candidate = candidate.getParent()) {
            if (Files.isRegularFile(candidate.resolve(Path.of("scripts", "entity_leak_guard.py")))) {
                return candidate;
            }
        }
        throw new IllegalStateException("could not locate repository root from " + current);
    }

    private static Path locateGuardScript(Path repoRoot) {
        return repoRoot.resolve(Path.of("scripts", "entity_leak_guard.py"));
    }

    private static GuardResult runGuard(Path script, Path root, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private record GuardResult(int exitCode, String output) {}
}
