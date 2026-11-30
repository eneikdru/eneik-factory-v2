package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification: runs the real {@code scripts/entity_leak_guard.py}
 * against seeded fixture repositories. A fixture branch containing a blocked
 * token must produce a blocked outcome (non-zero exit); a clean branch must
 * produce an allowed outcome (zero exit).
 *
 * <p>Fixtures are created in a JUnit {@link TempDir} with fixed, synthetic
 * tokens so the outcome is reproducible. No network, no git history required.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixture-salt-0001";
    private static final String BLOCKED_TOKEN = "ENT-042";

    @Test
    void blockedTokenInFixtureBranchProducesBlockedOutcome(@TempDir Path repo) throws Exception {
        Path guard = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\""
                        + EntityLeakGuardLogic.saltedDigest(SALT, BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path seeded = repo.resolve("src/leaky.txt");
        Files.createDirectories(seeded.getParent());
        Files.writeString(seeded, "line one\nthis line contains " + BLOCKED_TOKEN + "\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(guard, repo, blockedHashes);

        assertEquals(1, result.exitCode,
                "a seeded blocked token must produce a blocked (exit 1) outcome; stderr=" + result.stderr);
        assertTrue(result.stdout.contains("src/leaky.txt"),
                "offending file must be reported; stdout=" + result.stdout);
        assertTrue(result.stdout.contains(":2") || result.stdout.contains("line 2"),
                "offending line number must be reported; stdout=" + result.stdout);
        assertFalse(result.stdout.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed; stdout=" + result.stdout);
    }

    @Test
    void cleanFixtureBranchProducesAllowedOutcome(@TempDir Path repo) throws Exception {
        Path guard = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\""
                        + EntityLeakGuardLogic.saltedDigest(SALT, BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path clean = repo.resolve("src/clean.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "line one\nthis line contains ENT-777\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(guard, repo, blockedHashes);

        assertEquals(0, result.exitCode,
                "a clean branch must produce an allowed (exit 0) outcome; stderr=" + result.stderr);
        assertFalse(result.stdout.contains("src/clean.txt"),
                "clean file must not be reported; stdout=" + result.stdout);
    }

    private static Path locateGuardScript() {
        Path cwd = Path.of("").toAbsolutePath();
        Path candidate = cwd.resolve("scripts/entity_leak_guard.py");
        if (Files.exists(candidate)) {
            return candidate;
        }
        Path parent = cwd.getParent();
        if (parent != null) {
            Path parentCandidate = parent.resolve("scripts/entity_leak_guard.py");
            if (Files.exists(parentCandidate)) {
                return parentCandidate;
            }
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from " + cwd);
    }

    private static ProcessResult runGuard(Path guard, Path repo, Path blockedHashes) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", repo.toString(),
                "--blocked-hashes", blockedHashes.toString());
        pb.redirectErrorStream(false);
        Process p = pb.start();
        String stdout = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IllegalStateException("guard timed out");
        }
        return new ProcessResult(p.exitValue(), stdout, stderr);
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
