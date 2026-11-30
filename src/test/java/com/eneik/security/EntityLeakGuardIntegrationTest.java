package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit gate.
 *
 * <p>Each test materialises a fixture repository (a stand-in for a branch checkout)
 * containing the guard script, the blocked-hash registry and a candidate file, then
 * runs the guard exactly as CI would. A seeded blocked token must produce a blocked
 * outcome; a clean fixture must produce an allowed outcome.
 */
class EntityLeakGuardIntegrationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json";
    private static final String FIXED_SALT = "qa-fixed-salt-0002";

    @TempDir
    Path fixtureRoot;

    private Path sourceRepoRoot;

    @BeforeEach
    void prepareFixture() throws IOException {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null && !Files.exists(candidate.resolve(GUARD_SCRIPT))) {
            candidate = candidate.getParent();
        }
        assertTrue(candidate != null, "could not locate repository root containing " + GUARD_SCRIPT);
        sourceRepoRoot = candidate;

        copyIntoFixture(GUARD_SCRIPT);
        copyIntoFixture(BLOCKED_HASHES);
    }

    @Test
    @DisplayName("a fixture branch with a seeded blocked token yields a blocked outcome")
    void seededBlockedTokenBlocksTheBranch() throws Exception {
        Path seeded = fixtureRoot.resolve("src/feature/Seeded.java");
        Files.createDirectories(seeded.getParent());
        Files.writeString(seeded, "class Seeded { String v = \"INJECTED_BLOCKED_TOKEN_QA\"; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(fixtureRoot.resolve("src"));

        assertNotEquals(0, result.exitCode, "seeded blocked token must block the branch");
        assertTrue(result.stdout.contains("Seeded.java") || result.stderr.contains("Seeded.java"),
                "blocked outcome must name the offending file");
    }

    @Test
    @DisplayName("a clean fixture branch yields an allowed outcome")
    void cleanBranchIsAllowed() throws Exception {
        Path clean = fixtureRoot.resolve("src/feature/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class Clean { String v = \"ENT-001\"; }\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(fixtureRoot.resolve("src"));

        assertEquals(0, result.exitCode, "clean branch must be allowed, stderr=" + result.stderr);
    }

    private void copyIntoFixture(String relative) throws IOException {
        Path source = sourceRepoRoot.resolve(relative);
        Path target = fixtureRoot.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
    }

    private GuardResult runGuard(Path target) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                fixtureRoot.resolve(GUARD_SCRIPT).toString(),
                "--path", target.toString(),
                "--salt", FIXED_SALT);
        pb.directory(fixtureRoot.toFile());
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
