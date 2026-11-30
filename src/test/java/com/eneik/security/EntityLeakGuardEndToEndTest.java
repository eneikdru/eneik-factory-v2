package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end coverage of the operator journey: run the local verification runner on a
 * repository that contains a leak. The run must abort before commit, and the operator must
 * see the offending file and line without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-salt";

    @TempDir
    Path repo;

    private void seedRepoWithLeak() throws IOException {
        Path blocklist = repo.resolve("blocked_hashes.json");
        String digest = EntityLeakGuard.saltedDigest(SALT, "ENT-042");
        Files.writeString(blocklist,
                "{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\"" + digest + "\"]\n}\n",
                StandardCharsets.UTF_8);
        Path src = repo.resolve("src/Leaky.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "class Leaky { String x = \"ENT-042\"; }\n", StandardCharsets.UTF_8);
    }

    @Test
    void runnerAbortsBeforeCommitOnLeak() throws IOException {
        seedRepoWithLeak();

        EntityLeakGuard.RunOutcome outcome = EntityLeakGuard.runLocalVerification(repo);

        assertTrue(outcome.abortedBeforeCommit(), "the run must abort before commit");
        assertEquals(1, outcome.exitCode());
    }

    @Test
    void operatorSeesFileAndLineWithoutBlockedValue() throws IOException {
        seedRepoWithLeak();

        EntityLeakGuard.RunOutcome outcome = EntityLeakGuard.runLocalVerification(repo);

        String report = outcome.operatorReport();
        assertTrue(report.contains("src/Leaky.java"), "report must name the offending file");
        assertTrue(report.contains(":1"), "report must name the offending line");
        assertFalse(report.contains("ENT-042"), "report must not print the blocked value");
    }

    @Test
    void cleanRepoDoesNotAbort() throws IOException {
        Path blocklist = repo.resolve("blocked_hashes.json");
        String digest = EntityLeakGuard.saltedDigest(SALT, "ENT-042");
        Files.writeString(blocklist,
                "{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\"" + digest + "\"]\n}\n",
                StandardCharsets.UTF_8);
        Path src = repo.resolve("src/Clean.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "class Clean {}\n", StandardCharsets.UTF_8);

        EntityLeakGuard.RunOutcome outcome = EntityLeakGuard.runLocalVerification(repo);

        assertFalse(outcome.abortedBeforeCommit());
        assertEquals(0, outcome.exitCode());
    }
}
