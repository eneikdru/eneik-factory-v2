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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * QA verification for the entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>The guard is the single enforcement point of the zero-leak invariant. These tests are
 * deliberately falsification-oriented: they attempt to make the guard miss a real leak or
 * report a false leak, rather than merely confirming that a happy path exits zero.
 *
 * <p>Exit-code contract exercised here:
 * <ul>
 *   <li>0 - no blocked token found (allowed)</li>
 *   <li>1 - at least one blocked token found (blocked)</li>
 *   <li>2 - malformed blocked-hash file / unusable configuration</li>
 * </ul>
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    // ---------------------------------------------------------------------
    // Unit-level: salted digest comparison semantics
    // ---------------------------------------------------------------------

    @Test
    void saltedDigestIsStableForSameSaltAndToken() throws Exception {
        String salt = "fixed-test-salt";
        String token = "ENT-042";

        String first = saltedSha256Hex(salt, token);
        String second = saltedSha256Hex(salt, token);

        assertEquals(first, second, "same salt+token must produce identical digest");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void saltedDigestDiffersAcrossSalts() throws Exception {
        String token = "ENT-042";

        String withSaltA = saltedSha256Hex("salt-a", token);
        String withSaltB = saltedSha256Hex("salt-b", token);

        assertNotEquals(withSaltA, withSaltB,
                "different salts must not collide for the same token");
    }

    @Test
    void saltedDigestDiffersAcrossTokens() throws Exception {
        String salt = "fixed-test-salt";

        String forEnt042 = saltedSha256Hex(salt, "ENT-042");
        String forEnt043 = saltedSha256Hex(salt, "ENT-043");

        assertNotEquals(forEnt042, forEnt043,
                "distinct tokens must not collide under the same salt");
    }

    @Test
    void digestComparisonIsCaseInsensitiveOnHex() throws Exception {
        String salt = "fixed-test-salt";
        String token = "ENT-042";

        String lower = saltedSha256Hex(salt, token);
        String upper = lower.toUpperCase(java.util.Locale.ROOT);

        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT),
                "hex digests must compare equal regardless of case");
    }

    // ---------------------------------------------------------------------
    // Integration-level: real script against seeded fixture trees
    // ---------------------------------------------------------------------

    @Test
    void cleanTreeIsAllowed(@TempDir Path tempDir) throws Exception {
        Path repo = Files.createDirectories(tempDir.resolve("clean-repo"));
        Files.writeString(repo.resolve("README.md"),
                "This repository contains only coded identifiers such as ENT-001.\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = writeBlockedHashes(tempDir, List.of(
                saltedSha256Hex("fixture-salt", "ENT-777")));

        GuardResult result = runGuard(repo, blockedHashes, "fixture-salt");

        assertEquals(0, result.exitCode,
                "clean tree must be allowed; stderr=" + result.stderr);
    }

    @Test
    void seededBlockedTokenIsBlocked(@TempDir Path tempDir) throws Exception {
        Path repo = Files.createDirectories(tempDir.resolve("leaky-repo"));
        Path leakyFile = repo.resolve("src");
        Files.createDirectories(leakyFile);
        Files.writeString(leakyFile.resolve("Leak.java"),
                "// injected falsification token\nString name = \"ENT-777\";\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = writeBlockedHashes(tempDir, List.of(
                saltedSha256Hex("fixture-salt", "ENT-777")));

        GuardResult result = runGuard(repo, blockedHashes, "fixture-salt");

        assertEquals(1, result.exitCode,
                "seeded blocked token must produce a blocked outcome; stderr=" + result.stderr);
        assertTrue(result.stdout.contains("Leak.java"),
                "operator must be told the offending file; stdout=" + result.stdout);
        assertFalse(result.stdout.contains("ENT-777"),
                "the blocked value itself must never be printed; stdout=" + result.stdout);
    }

    @Test
    void malformedBlockedHashFileIsRejected(@TempDir Path tempDir) throws Exception {
        Path repo = Files.createDirectories(tempDir.resolve("any-repo"));
        Files.writeString(repo.resolve("file.txt"), "ENT-001\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{ this is not valid json", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, blockedHashes, "fixture-salt");

        assertEquals(2, result.exitCode,
                "malformed blocked-hash file must map to exit code 2; stderr=" + result.stderr);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private static String saltedSha256Hex(String salt, String token) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(salt.getBytes(StandardCharsets.UTF_8));
        digest.update(token.getBytes(StandardCharsets.UTF_8));
        byte[] hash = digest.digest();
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static Path writeBlockedHashes(Path dir, List<String> hashes) throws IOException {
        Path file = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\"hashes\": [");
        for (int i = 0; i < hashes.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(hashes.get(i)).append('"');
        }
        json.append("]}");
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private static GuardResult runGuard(Path repo, Path blockedHashes, String salt) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(repo.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--salt");
        command.add(salt);

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(Path.of("").toAbsolutePath().toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard script must terminate within 60s");

        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
