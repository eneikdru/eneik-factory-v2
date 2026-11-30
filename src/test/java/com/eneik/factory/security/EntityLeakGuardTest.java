package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a throw-away fixture tree and assert
 * that the guard fails (non-zero exit) and that its report names only the hash and the file path.
 * The plaintext blocked name is generated inside the test at runtime and never committed, so no
 * test depends on a plaintext blocked name existing inside the repository.
 */
class EntityLeakGuardTest {

    private static final Path GUARD = Path.of("scripts", "entity_leak_guard.py");

    @Test
    void guardScriptExists() {
        assertTrue(Files.isRegularFile(GUARD), "scripts/entity_leak_guard.py must exist");
    }

    @Test
    void sha256OfInjectedTokenMatchesBlockedHashFixture(@TempDir Path tmp) throws Exception {
        String token = "injected-blocked-token-" + System.nanoTime();
        String hash = sha256Hex(token);

        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"blocked_hashes\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path leaking = tmp.resolve("leaking.txt");
        Files.writeString(leaking, "prefix " + token + " suffix", StandardCharsets.UTF_8);

        String content = Files.readString(leaking, StandardCharsets.UTF_8);
        assertTrue(content.contains(token));
        assertEquals(hash, sha256Hex(token));
        assertNotEquals(hash, sha256Hex(token + "x"));
    }

    @Test
    void guardFailsOnSeededLeakingTreeAndReportsOnlyHashAndPath(@TempDir Path tmp) throws Exception {
        String token = "injected-blocked-token-" + System.nanoTime();
        String hash = sha256Hex(token);

        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"blocked_hashes\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path tree = tmp.resolve("tree");
        Files.createDirectories(tree);
        Path leaking = tree.resolve("leaking.txt");
        Files.writeString(leaking, "prefix " + token + " suffix", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blocked, tree);

        assertNotEquals(0, result.exitCode(),
                "guard must exit non-zero when a blocked token is present; stdout=" + result.stdout());
        String report = result.stdout() + result.stderr();
        assertTrue(report.contains(hash), "report must name the offending hash");
        assertTrue(report.contains("leaking.txt"), "report must name the offending file path");
        assertFalse(report.contains(token), "report must never echo the plaintext blocked name");
    }

    @Test
    void guardPassesOnCleanTree(@TempDir Path tmp) throws Exception {
        String token = "injected-blocked-token-" + System.nanoTime();
        String hash = sha256Hex(token);

        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"blocked_hashes\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path tree = tmp.resolve("tree");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("clean.txt"), "nothing to see here", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(blocked, tree);

        assertEquals(0, result.exitCode(),
                "guard must exit zero on a clean tree; stdout=" + result.stdout()
                        + " stderr=" + result.stderr());
    }

    private static ProcessResult runGuard(Path blocked, Path tree) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(List.of(
                "python3", GUARD.toString(),
                "--blocked-hashes", blocked.toString(),
                "--root", tree.toString()));
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
