package com.eneik.factory.security;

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
 * Integration-level verification: the registry of blocked digests and the guard gate are wired
 * together, so a fixture branch carrying a seeded blocked token produces a blocked outcome and a
 * clean branch produces an allowed one.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt";
    private static final String SEEDED_TOKEN = "Seeded-Blocked-Token-7";

    @TempDir
    Path repoRoot;

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private Path seedRegistry() throws IOException {
        Path registry = repoRoot.resolve("blocked_hashes.json");
        Files.writeString(registry, sha256Hex(SALT, SEEDED_TOKEN) + "\n", StandardCharsets.UTF_8);
        return registry;
    }

    private Path seedBranch(String branchName, String fileContent) throws IOException {
        Path branch = repoRoot.resolve("branches").resolve(branchName);
        Files.createDirectories(branch);
        Files.writeString(branch.resolve("content.txt"), fileContent, StandardCharsets.UTF_8);
        return branch;
    }

    private int runGate(Path registry, Path branch) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes", registry.toString(),
                "--salt", SALT,
                "--scan", branch.toString());
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        process.getErrorStream().readAllBytes();
        return process.waitFor();
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path registry = seedRegistry();
        Path branch = seedBranch("feature-leak", "ENT-010\n" + SEEDED_TOKEN + "\n");

        int exit = runGate(registry, branch);

        assertEquals(1, exit, "a branch carrying a seeded blocked token must be blocked");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path registry = seedRegistry();
        Path branch = seedBranch("feature-clean", "ENT-011 SLOT-03\n");

        int exit = runGate(registry, branch);

        assertEquals(0, exit, "a clean branch must be allowed");
    }

    @Test
    void registryAndGateAgreeOnTheSameFixture() throws Exception {
        Path registry = seedRegistry();
        Path leak = seedBranch("feature-leak", SEEDED_TOKEN + "\n");
        Path clean = seedBranch("feature-clean", "ENT-012\n");

        int leakExit = runGate(registry, leak);
        int cleanExit = runGate(registry, clean);

        assertTrue(leakExit != cleanExit,
                "the gate must discriminate between the seeded leak and the clean branch");
        assertFalse(leakExit == 0, "the seeded leak must never be allowed");
    }
}
