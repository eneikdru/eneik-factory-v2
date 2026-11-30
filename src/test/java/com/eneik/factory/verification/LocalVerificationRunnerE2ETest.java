package com.eneik.factory.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: runs LocalVerificationRunner on a clean copy of the repository
 * and asserts the gate passes with 86 entities scanned and 0 matches.
 */
class LocalVerificationRunnerE2ETest {

    @Test
    void cleanRepositoryPassesGate(@TempDir Path tmp) throws Exception {
        Path repoRoot = tmp.resolve("repo");
        Path scripts = Files.createDirectories(repoRoot.resolve("scripts"));
        Path docs = Files.createDirectories(repoRoot.resolve("docs/factory-2.0"));

        Files.copy(Path.of("scripts/entity_leak_guard.py").toAbsolutePath(),
                scripts.resolve("entity_leak_guard.py"));
        Files.copy(Path.of("docs/factory-2.0/blocked_hashes.json").toAbsolutePath(),
                docs.resolve("blocked_hashes.json"));

        Path scanRoot = Files.createDirectories(repoRoot.resolve("tree"));
        Files.writeString(scanRoot.resolve("clean.txt"), "clean content\n");

        LocalVerificationRunner runner = new LocalVerificationRunner(
                repoRoot,
                scripts.resolve("entity_leak_guard.py"),
                docs.resolve("blocked_hashes.json"),
                scanRoot);

        LocalVerificationRunner.VerificationResult result = runner.run();

        assertTrue(result.passed(), "gate must pass on a clean tree; output=" + result.rawOutput());
        assertEquals(0, result.matches(), "clean tree must have 0 matches");
        assertEquals(86, result.entitiesScanned(),
                "clean tree must scan 86 entities; output=" + result.rawOutput());
    }
}
