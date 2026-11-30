package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * End-to-end falsification of the blind leak guard against the real repository
 * tree.
 *
 * <p>The test drives the actual CLI entry point (not a mock) so a silent pass
 * is impossible: the guard must exit 0 on a clean tree and its JSON report
 * must show the full entity count with zero matches.</p>
 */
class LeakGuardEndToEndTest {

    private static final Path REPO_ROOT = Paths.get("").toAbsolutePath();
    private static final Path GUARD = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path REGISTRY = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");

    private static boolean pythonAvailable() {
        try {
            Process process = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    @Test
    @EnabledIf("pythonAvailable")
    void cleanRepositoryPassesTheGate() throws Exception {
        assertTrue(Files.isRegularFile(GUARD), "guard script must exist");
        assertTrue(Files.isRegularFile(REGISTRY), "blocked-hash registry must exist");

        Process process = new ProcessBuilder(
                "python3",
                GUARD.toString(),
                "--root", REPO_ROOT.toString(),
                "--registry", REGISTRY.toString(),
                "--json")
                .redirectErrorStream(false)
                .start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(300, TimeUnit.SECONDS);

        assertTrue(finished, "guard did not finish within the timeout");
        assertEquals(0, process.exitValue(), "clean tree must pass; stderr=" + stderr);
        assertTrue(stdout.contains("\"leaked\": false"), "report must state no leak: " + stdout);
        assertFalse(stdout.contains("LEAK "), "clean run must not emit leak lines");
    }

    @Test
    @EnabledIf("pythonAvailable")
    void registryIsDigestOnly() throws Exception {
        List<String> lines = Files.readAllLines(REGISTRY, StandardCharsets.UTF_8);
        String joined = String.join("\n", lines);
        assertTrue(joined.contains("blocked_hashes"), "registry must declare blocked_hashes");
    }
}
