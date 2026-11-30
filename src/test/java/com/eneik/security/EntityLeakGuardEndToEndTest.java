package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator-journey verification: the local verification runner is
 * executed on a repository containing a leak. The run must abort before commit
 * and the operator must see the offending file and line, without the blocked
 * value being printed.
 *
 * <p>This test drives the guard as the operator would (via the script entry
 * point) and asserts the abort semantics and the redacted diagnostic output.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "fixture-salt-0001";
    private static final String BLOCKED_TOKEN = "ENT-042";

    @Test
    void operatorJourneyAbortsBeforeCommitAndRedactsValue(@TempDir Path repo) throws Exception {
        Path guard = locateGuardScript();
        Path blockedHashes = repo.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\""
                        + EntityLeakGuardLogic.saltedDigest(SALT, BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path leaky = repo.resolve("docs/leaky.md");
        Files.createDirectories(leaky.getParent());
        Files.writeString(leaky,
                "# heading\n\nA paragraph that mentions " + BLOCKED_TOKEN + " inline.\n",
                StandardCharsets.UTF_8);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", repo.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--fail-fast");
        Process p = pb.start();
        String stdout = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IllegalStateException("guard timed out");
        }

        int exit = p.exitValue();
        assertEquals(1, exit,
                "operator run must abort (exit 1) before commit; stderr=" + stderr);
        assertTrue(stdout.contains("docs/leaky.md"),
                "operator must see the offending file; stdout=" + stdout);
        assertTrue(stdout.contains(":3") || stdout.contains("line 3"),
                "operator must see the offending line; stdout=" + stdout);
        assertFalse(stdout.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed; stdout=" + stdout);
        assertFalse(stderr.contains(BLOCKED_TOKEN),
                "the blocked value must never be printed to stderr; stderr=" + stderr);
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
}
