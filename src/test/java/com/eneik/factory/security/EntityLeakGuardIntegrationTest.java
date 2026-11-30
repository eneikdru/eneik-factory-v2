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
 * Integration layer of the QA pyramid for the entity leak guard.
 *
 * <p>Drives the guard over a fixture branch tree: a seeded blocked token must produce a blocked
 * (PR-rejected) outcome, and a clean branch must produce an allowed one. The fixture salt is fixed
 * so the digest comparison is reproducible.
 */
class EntityLeakGuardIntegrationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String FIXED_SALT = "qa-integration-salt-5447f7f2";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branch) throws Exception {
        String blockedToken = "ENT-013";
        Path blocked = writeBlockedHashes(branch, blockedToken);
        writeBranchFile(branch, "src/main/java/com/eneik/factory/registry/CodedEntity.java",
                "// seeded leak: " + blockedToken + "\n");

        GuardResult result = runGuard(branch, blocked);

        assertEquals(1, result.exitCode, "seeded blocked token must block the branch: " + result.stderr);
        assertFalse(result.stdout.contains(blockedToken), "blocked value must never be printed");
        assertTrue(result.stdout.contains("CodedEntity.java"),
                "offending file must be named in the blocked outcome: " + result.stdout);
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path branch) throws Exception {
        Path blocked = writeBlockedHashes(branch, "ENT-013");
        writeBranchFile(branch, "src/main/java/com/eneik/factory/registry/CodedEntity.java",
                "// clean: ENT-999 is not blocked\n");

        GuardResult result = runGuard(branch, blocked);

        assertEquals(0, result.exitCode, "clean branch must be allowed: " + result.stderr);
    }

    private static Path writeBlockedHashes(Path branch, String blockedToken) throws Exception {
        Path blocked = branch.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\n  \"salt\": \"" + FIXED_SALT + "\",\n  \"hashes\": [\""
                        + sha256Hex(FIXED_SALT + blockedToken) + "\"]\n}\n",
                StandardCharsets.UTF_8);
        return blocked;
    }

    private static void writeBranchFile(Path branch, String relative, String content) throws IOException {
        Path file = branch.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static GuardResult runGuard(Path branch, Path blocked) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes", blocked.toAbsolutePath().toString(),
                "--target", branch.toAbsolutePath().toString());
        pb.directory(branch.toFile());
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
