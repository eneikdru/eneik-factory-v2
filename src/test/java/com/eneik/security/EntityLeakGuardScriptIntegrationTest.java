package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
 * Integration test that drives the real {@code scripts/entity_leak_guard.py} against a seeded
 * leaking tree and asserts the process refuses the tree with a non-zero exit code.
 *
 * <p>This is the falsification half of the gate: the unit tests prove the hash comparison logic,
 * this test proves the shipped script actually wires that logic to a non-zero exit status.
 */
class EntityLeakGuardScriptIntegrationTest {

    private static final String SEEDED_BLOCKED_NAME = "seeded-blocked-entity-name";

    @Test
    void scriptRefusesSeededLeakingTreeWithNonZeroExit(@TempDir Path tree) throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py");
        assertTrue(Files.isRegularFile(script), "entity_leak_guard.py must exist at scripts/entity_leak_guard.py");

        String blockedHash = EntityLeakGuardFalsificationTest.sha256Hex(SEEDED_BLOCKED_NAME);
        Path blockedHashes = tree.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        Path leakingFile = tree.resolve("docs/leaking-fixture.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, SEEDED_BLOCKED_NAME + "\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must refuse a leaking tree with a non-zero exit code");
        assertTrue(
                result.stdout().contains(blockedHash) || result.stderr().contains(blockedHash),
                "guard output must name the offending hash");
        assertTrue(
                result.stdout().contains("docs/leaking-fixture.md") || result.stderr().contains("docs/leaking-fixture.md"),
                "guard output must name the offending file path");
    }

    @Test
    void scriptAcceptsCleanTreeWithZeroExit(@TempDir Path tree) throws Exception {
        Path script = Path.of("scripts/entity_leak_guard.py");
        String blockedHash = EntityLeakGuardFalsificationTest.sha256Hex(SEEDED_BLOCKED_NAME);
        Path blockedHashes = tree.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        Path cleanFile = tree.resolve("docs/clean.md");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tree, blockedHashes);

        assertEquals(0, result.exitCode(), "guard must accept a clean tree");
    }

    private static ProcessResult runGuard(Path script, Path tree, Path blockedHashes) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toAbsolutePath().toString(),
                "--root",
                tree.toAbsolutePath().toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    record ProcessResult(int exitCode, String stdout, String stderr) {}
}
