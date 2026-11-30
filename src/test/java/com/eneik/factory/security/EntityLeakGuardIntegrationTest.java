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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit integration.
 *
 * <p>Two fixture branches are materialised on disk: one seeded with a blocked token and one
 * clean. The guard is executed as a real subprocess against each, and the resulting outcome
 * (blocked / allowed) is asserted together with the audit line the guard emits.
 *
 * <p>Determinism: fixed salt, fixed fixtures, no wall-clock or random input.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "integration-test-fixed-salt-0002";

    @TempDir
    Path tempDir;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path branch = Files.createDirectories(tempDir.resolve("branch-blocked"));
        String token = "ENT-021";
        Path blocked = writeBlockedHashes(branch, token);
        writeFile(branch, "src/main/java/com/eneik/factory/registry/CodedEntity.java", "// leaked " + token + "\n");

        GuardResult result = runGuard(branch, blocked);

        assertEquals(1, result.exitCode, "a branch seeded with a blocked token must be blocked");
        assertTrue(result.stderr.contains("src/main/java/com/eneik/factory/registry/CodedEntity.java"),
                "the offending file must be named in the audit output");
        assertFalse(result.stderr.contains(token), "the blocked value must never be printed");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path branch = Files.createDirectories(tempDir.resolve("branch-clean"));
        Path blocked = writeBlockedHashes(branch, "ENT-021");
        writeFile(branch, "src/main/java/com/eneik/factory/registry/CodedEntity.java", "// ENT-001 is a coded entity\n");

        GuardResult result = runGuard(branch, blocked);

        assertEquals(0, result.exitCode, "a clean branch must be allowed");
    }

    @Test
    void registryFixtureWithBlockedTokenIsBlockedEvenWhenTokenAppearsInJson() throws Exception {
        Path branch = Files.createDirectories(tempDir.resolve("branch-registry"));
        String token = "ENT-055";
        Path blocked = writeBlockedHashes(branch, token);
        writeFile(
                branch,
                "src/main/resources/ontology/entity-registry.json",
                "{\"entities\":[{\"code\":\"" + token + "\",\"slot\":\"SLOT-03\"}]}\n");

        GuardResult result = runGuard(branch, blocked);

        assertEquals(1, result.exitCode, "a blocked token inside the registry fixture must be blocked");
        assertFalse(result.stderr.contains(token), "the blocked value must never be printed");
    }

    private Path writeBlockedHashes(Path root, String token) throws Exception {
        Path blocked = root.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\"salt\":\"" + FIXED_SALT + "\",\"hashes\":[\"" + sha256Hex(FIXED_SALT + token) + "\"]}",
                StandardCharsets.UTF_8);
        return blocked;
    }

    private static void writeFile(Path root, String relative, String content) throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private GuardResult runGuard(Path repoRoot, Path blockedHashes) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(repoRoot.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
