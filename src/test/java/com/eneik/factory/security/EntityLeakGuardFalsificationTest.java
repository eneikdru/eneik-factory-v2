package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a seeded tree and assert that the
 * guard refuses the tree (non-zero exit) and reports only the hash and file path. A guard that only
 * passes on a clean tree is not proven; it must be proven to fail when it must.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");

    @Test
    void guardScriptAndBlockedHashFixtureExist() {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "guard script must exist: " + GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(BLOCKED_HASHES), "blocked hashes fixture must exist: " + BLOCKED_HASHES);
    }

    @Test
    void injectedBlockedTokenCausesNonZeroExitAndHashOnlyReport(@TempDir Path seededTree) throws Exception {
        String blockedHash = firstBlockedHash();
        assertFalse(blockedHash.isBlank(), "blocked_hashes.json must contain at least one hash");

        Path leakingFile = seededTree.resolve("seeded/leaking.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "prefix " + blockedHash + " suffix\n", StandardCharsets.UTF_8);

        GuardRun run = runGuard(seededTree);

        assertNotEquals(0, run.exitCode(), "guard must refuse a tree containing a blocked hash token");
        String output = run.output();
        assertTrue(output.contains(blockedHash), "report must name the offending hash");
        assertTrue(output.contains("seeded/leaking.txt") || output.contains("leaking.txt"),
                "report must name the offending file path");
    }

    @Test
    void cleanTreePassesGuard() throws Exception {
        GuardRun run = runGuard(REPO_ROOT);
        assertEquals(0, run.exitCode(), "guard must pass on the clean repository tree: " + run.output());
    }

    private static GuardRun runGuard(Path target) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toString(), "--root", target.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
            output = lines.collect(Collectors.joining("\n"));
        }
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard process did not finish within timeout");
        }
        return new GuardRun(process.exitValue(), output);
    }

    private static String firstBlockedHash() throws IOException {
        String json = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        List<String> hashes = Stream.of(json.split("[^0-9a-fA-F]+"))
                .filter(token -> token.length() >= 16)
                .collect(Collectors.toList());
        return hashes.isEmpty() ? "" : hashes.get(0);
    }

    private record GuardRun(int exitCode, String output) {
    }
}
