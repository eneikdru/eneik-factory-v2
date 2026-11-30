package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + audit wiring of the leak guard.
 *
 * <p>Two fixture branches are simulated as two throwaway working trees: one seeded with a blocked
 * token (must produce a blocked outcome) and one clean (must produce an allowed outcome). The
 * assertion is on the real process exit code, which is the contract the audit gate consumes.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SEEDED_TOKEN = "Seeded-Blocked-Token-For-Integration";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branch) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = writeBlockedHashes(branch, SEEDED_TOKEN);
        Path seeded = branch.resolve("docs/notes.md");
        Files.createDirectories(seeded.getParent());
        Files.writeString(seeded, "prefix " + SEEDED_TOKEN + " suffix\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(script, branch, blockedHashes);

        assertNotEquals(0, exitCode, "seeded blocked token must yield a blocked outcome");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path branch) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = writeBlockedHashes(branch, SEEDED_TOKEN);
        Path clean = branch.resolve("docs/notes.md");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "no secrets here\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(script, branch, blockedHashes);

        assertEquals(0, exitCode, "clean branch must yield an allowed outcome");
    }

    @Test
    void malformedBlockedHashesFileIsRejected(@TempDir Path branch) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = branch.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{not valid json", StandardCharsets.UTF_8);
        Files.writeString(branch.resolve("a.txt"), "content\n", StandardCharsets.UTF_8);

        int exitCode = runGuard(script, branch, blockedHashes);

        assertNotEquals(0, exitCode, "malformed blocked-hashes input must fail closed");
    }

    private static Path writeBlockedHashes(Path branch, String token) throws Exception {
        Path blockedHashes = branch.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked\": [\"" + sha256Hex(token) + "\"]}",
                StandardCharsets.UTF_8);
        return blockedHashes;
    }

    private static int runGuard(Path script, Path branch, Path blockedHashes)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toAbsolutePath().toString());
        command.add("--root");
        command.add(branch.toAbsolutePath().toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(branch.toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(stderr.length() >= 0, "stderr must be readable");
        return process.exitValue();
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException(
                "scripts/entity_leak_guard.py not found relative to " + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
