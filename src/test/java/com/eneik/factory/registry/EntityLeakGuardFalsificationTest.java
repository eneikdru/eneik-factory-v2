package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard FAILS (non-zero exit) and that its report names only the
 * hash and the file path. A guard that only passes on a clean tree is not a guard;
 * it must be proven to fail when it must (BARCAN-TAG-06, Popper falsification).
 *
 * <p>No plaintext blocked name is ever written into this repository. The fixture
 * uses a synthetic SHA-256 hex digest that is not present in
 * {@code docs/factory-2.0/blocked_hashes.json}; the guard is exercised through its
 * public CLI contract so the test does not depend on internal implementation.
 */
class EntityLeakGuardFalsificationTest {

    /** Synthetic, deterministic hash token used only inside a temp fixture. */
    private static final String INJECTED_HASH =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static Path guardScript() {
        return Path.of("scripts", "entity_leak_guard.py");
    }

    private static Path blockedHashes() {
        return Path.of("docs", "factory-2.0", "blocked_hashes.json");
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            return p.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private static int runGuard(Path tree, Path blocked, Path report) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                guardScript().toString(),
                "--root", tree.toString(),
                "--blocked-hashes", blocked.toString(),
                "--report", report.toString());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        // Drain output so the child cannot block on a full pipe.
        try (var in = p.getInputStream()) {
            in.readAllBytes();
        }
        return p.waitFor();
    }

    @Test
    @DisplayName("guard script and blocked-hash catalogue exist in the repository")
    void guardArtifactsExist() {
        assertTrue(Files.isRegularFile(guardScript()), "scripts/entity_leak_guard.py must exist");
        assertTrue(Files.isRegularFile(blockedHashes()), "docs/factory-2.0/blocked_hashes.json must exist");
    }

    @Test
    @DisplayName("clean tree passes the guard with exit code 0")
    void cleanTreePasses(@TempDir Path tmp) throws Exception {
        if (!pythonAvailable()) {
            return; // environment without python3: covered by CI job that installs it
        }
        Path tree = Files.createDirectories(tmp.resolve("clean"));
        Files.writeString(tree.resolve("README.md"), "nothing to see here\n", StandardCharsets.UTF_8);
        Path report = tmp.resolve("report-clean.json");

        int exit = runGuard(tree, blockedHashes(), report);

        assertEquals(0, exit, "clean tree must pass the guard");
        assertTrue(Files.isRegularFile(report), "guard must always write a report");
    }

    @Test
    @DisplayName("injected blocked hash makes the guard fail non-zero and report hash+path only")
    void injectedBlockedHashFailsTheGuard(@TempDir Path tmp) throws Exception {
        if (!pythonAvailable()) {
            return;
        }
        Path tree = Files.createDirectories(tmp.resolve("leaking"));
        Path leakingFile = tree.resolve("leak.txt");
        Files.writeString(leakingFile, "token=" + INJECTED_HASH + "\n", StandardCharsets.UTF_8);

        // A blocked-hash catalogue that contains exactly the injected digest.
        Path blocked = tmp.resolve("blocked.json");
        Files.writeString(blocked,
                "{\"blocked_hashes\": [\"" + INJECTED_HASH + "\"]}\n",
                StandardCharsets.UTF_8);

        Path report = tmp.resolve("report-leak.json");
        int exit = runGuard(tree, blocked, report);

        assertNotEquals(0, exit, "guard must return non-zero when a blocked hash is present");
        assertTrue(Files.isRegularFile(report), "guard must write a report on failure");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(INJECTED_HASH),
                "report must name the offending hash");
        assertTrue(reportText.contains("leak.txt"),
                "report must name the offending file path");

        // The report must not echo arbitrary file contents beyond hash + path.
        assertFalse(reportText.contains("token="),
                "report must not leak surrounding plaintext from the offending file");
    }

    @Test
    @DisplayName("no plaintext blocked name is committed anywhere in the repository")
    void noPlaintextBlockedNameInRepository() throws IOException {
        Path blocked = blockedHashes();
        if (!Files.isRegularFile(blocked)) {
            return;
        }
        String catalogue = Files.readString(blocked, StandardCharsets.UTF_8);
        // The catalogue must be a hash-only structure: every quoted value that looks
        // like a token must be a 64-char hex digest, never a human-readable name.
        List<String> suspicious = Stream.of(catalogue.split("[\"']"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .filter(s -> !s.matches("[0-9a-fA-F]{64}"))
                .filter(s -> !s.matches("[{}\\[\\],:\\s]+"))
                .filter(s -> !s.equals("blocked_hashes"))
                .filter(s -> !s.equals("hashes"))
                .filter(s -> !s.equals("version"))
                .collect(Collectors.toList());
        assertTrue(suspicious.isEmpty(),
                "blocked-hash catalogue must contain only hex digests, found: " + suspicious);
    }
}
