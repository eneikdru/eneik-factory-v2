package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the leak guard against seeded fixture trees.
 *
 * <p>Two symmetric fixtures are exercised through the real script: a branch whose content
 * carries a blocked token must yield a blocked outcome, and a clean branch must yield an
 * allowed outcome. This is the registry/audit integration contract expressed at the level
 * the guard actually observes (files on disk), so a regression in either direction fails.
 */
class EntityLeakGuardFixtureTest {

    private static final String SALT = "eneik-fixture-salt";
    private static final String BLOCKED_TOKEN = "Ford Prefect";

    private static Path scriptPath() {
        Path candidate = Path.of("scripts", "entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(candidate),
                "entity_leak_guard.py not present in this checkout; skipping fixture tests");
        return candidate;
    }

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path prepareFixture(Path root, boolean leaky) throws IOException {
        Path hashes = root.resolve("blocked_hashes.json");
        Files.writeString(hashes,
                "{\"salt\":\"" + SALT + "\",\"hashes\":[\""
                        + saltedDigest(SALT, BLOCKED_TOKEN) + "\"]}",
                StandardCharsets.UTF_8);

        Path scanRoot = Files.createDirectories(root.resolve("branch"));
        Path source = scanRoot.resolve("src/main/resources/registry/entities.json");
        Files.createDirectories(source.getParent());
        String body = leaky
                ? "[{\"id\":\"ENT-001\",\"name\":\"" + BLOCKED_TOKEN + "\"}]"
                : "[{\"id\":\"ENT-001\",\"slot\":\"SLOT-00\"}]";
        Files.writeString(source, body, StandardCharsets.UTF_8);
        return scanRoot;
    }

    private static int runGuard(Path root, Path scanRoot) throws Exception {
        Path script = scriptPath().toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", root.resolve("blocked_hashes.json").toAbsolutePath().toString(),
                "--scan-root", scanRoot.toAbsolutePath().toString());
        builder.directory(root.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        assertTrue(output.length() >= 0, "output captured");
        return process.exitValue();
    }

    @Test
    @DisplayName("seeded blocked token produces a blocked outcome")
    void seededBlockedTokenIsBlocked(@TempDir Path root) throws Exception {
        Path scanRoot = prepareFixture(root, true);
        int exitCode = runGuard(root, scanRoot);
        assertNotEquals(0, exitCode, "a branch containing a blocked token must be blocked");
    }

    @Test
    @DisplayName("clean branch produces an allowed outcome")
    void cleanBranchIsAllowed(@TempDir Path root) throws Exception {
        Path scanRoot = prepareFixture(root, false);
        int exitCode = runGuard(root, scanRoot);
        assertEquals(0, exitCode, "a clean branch must be allowed");
    }
}
