package com.eneik.factory.security;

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
 * End-to-end operator journey: the local verification runner is executed against a repository that
 * contains a leak. The run must abort before commit, and the operator must see the offending file
 * and line without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "eneik-leak-guard-test-salt";
    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox";

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutLeakingValue(@TempDir Path repo)
            throws IOException {
        Path registry = repo.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "[\"" + EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN) + "\"]",
                StandardCharsets.UTF_8);

        Path offending = repo.resolve("src/main/java/com/eneik/factory/Leaky.java");
        Files.createDirectories(offending.getParent());
        Files.writeString(
                offending,
                "class Leaky {\n    // owner " + BLOCKED_TOKEN + "\n}\n",
                StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scanTree(FIXED_SALT, registry, repo);

        assertEquals(EntityLeakGuard.ExitCode.BLOCKED, result.exitCode());
        assertTrue(result.abortsBeforeCommit(), "the runner must abort before commit on a leak");
        assertTrue(result.offendingFile().endsWith("Leaky.java"));
        assertEquals(2, result.offendingLine());

        String message = result.operatorMessage();
        assertTrue(message.contains("Leaky.java"), "operator must see the offending file");
        assertTrue(message.contains("2"), "operator must see the offending line number");
        assertFalse(message.contains(BLOCKED_TOKEN), "the blocked value must never be printed");
    }

    @Test
    void runnerProceedsOnCleanRepository(@TempDir Path repo) throws IOException {
        Path registry = repo.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "[\"" + EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN) + "\"]",
                StandardCharsets.UTF_8);

        Path clean = repo.resolve("src/main/java/com/eneik/factory/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "class Clean {\n    String id = \"ENT-001\";\n}\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scanTree(FIXED_SALT, registry, repo);

        assertEquals(EntityLeakGuard.ExitCode.ALLOWED, result.exitCode());
        assertFalse(result.abortsBeforeCommit());
    }

    @Test
    void runnerFailsClosedWhenRegistryIsMissing(@TempDir Path repo) throws IOException {
        Path missing = repo.resolve("does-not-exist.json");
        Path file = repo.resolve("src/main/java/com/eneik/factory/Any.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Any {}\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scanTree(FIXED_SALT, missing, repo);

        assertEquals(
                EntityLeakGuard.ExitCode.CONFIG_ERROR,
                result.exitCode(),
                "a missing registry must fail closed, never silently allow");
        assertTrue(result.abortsBeforeCommit());
    }
}
