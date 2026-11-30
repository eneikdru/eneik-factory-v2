package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + audit wiring of the leak guard.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked outcome; a clean branch
 * must produce an allowed outcome. The fixture is a real directory tree on disk so the guard is
 * exercised through its actual file-walking path rather than a mocked one.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-test-salt";
    private static final String SEEDED_TOKEN = "ENT-013";

    @TempDir
    Path repoRoot;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path blocked = writeBlockedHashes();
        writeFixtureBranch(true);

        GuardResult result = runGuard(blocked, repoRoot);

        assertEquals(1, result.exitCode(), "a branch containing the seeded token must be blocked");
        assertFalse(result.stdout().contains(SEEDED_TOKEN), "blocked value must not be printed");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path blocked = writeBlockedHashes();
        writeFixtureBranch(false);

        GuardResult result = runGuard(blocked, repoRoot);

        assertEquals(0, result.exitCode(), "a clean branch must be allowed");
    }

    private Path writeBlockedHashes() throws IOException, NoSuchAlgorithmException {
        String digest = sha256Hex(SALT + SEEDED_TOKEN);
        Path blocked = repoRoot.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return blocked;
    }

    private void writeFixtureBranch(boolean withLeak) throws IOException {
        Path src = repoRoot.resolve("src");
        Files.createDirectories(src);
        Files.writeString(src.resolve("Clean.java"),
                "class Clean { String id = \"ENT-001\"; }\n", StandardCharsets.UTF_8);

        Path docs = repoRoot.resolve("docs");
        Files.createDirectories(docs);
        String body = withLeak
                ? "registry note: " + SEEDED_TOKEN + "\n"
                : "registry note: ENT-002\n";
        Files.writeString(docs.resolve("registry.md"), body, StandardCharsets.UTF_8);
    }

    private GuardResult runGuard(Path blocked, Path scanRoot) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "entity_leak_guard.py must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked", blocked.toString(),
                "--scan", scanRoot.toString());
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, output);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout) {
    }
}
