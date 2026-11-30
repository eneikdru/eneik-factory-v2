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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification and regression suite for {@code scripts/entity_leak_guard.py}.
 *
 * <p>Epistemic stance (BARCAN-TAG-06, Popper): a clean run over a clean tree is
 * not evidence that the gate works. Each test here deliberately injects the
 * defect the gate exists to catch and asserts that the gate refuses. The
 * blocked token is generated inside the test and only its SHA-256 digest is
 * ever written to disk, so no plaintext blocked name is committed to the
 * repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_RELATIVE_PATH = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hashed.length * 2);
            for (byte b : hashed) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
        }
    }

    private static Path repositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve(GUARD_RELATIVE_PATH))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException(
                "could not locate repository root containing " + GUARD_RELATIVE_PATH);
    }

    private static Path guardScript() {
        return repositoryRoot().resolve(GUARD_RELATIVE_PATH);
    }

    private static Path writeRegistry(Path directory, List<String> digests) throws IOException {
        Path registry = directory.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static Path writeRegistryRaw(Path directory, String rawJson) throws IOException {
        Path registry = directory.resolve("blocked_hashes.json");
        Files.writeString(registry, rawJson, StandardCharsets.UTF_8);
        return registry;
    }

    private static ProcessResult runGuard(Path root, Path registry, boolean asJson) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript().toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        if (asJson) {
            command.add("--json");
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repositoryRoot().toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {
    }

    // ------------------------------------------------------------------
    // Unit-level falsification: hash comparison
    // ------------------------------------------------------------------

    @Test
    @DisplayName("injected blocked token is detected and the report names only hash and path")
    void injectedBlockedTokenIsDetected() throws Exception {
        // The plaintext token is generated here and never written to disk.
        String blockedToken = "Zq" + Long.toHexString(System.nanoTime()) + "Blocked";
        String digest = sha256Hex(blockedToken);

        Path scanRoot = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = scanRoot.resolve("Leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking {\n    String value = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));

        ProcessResult result = runGuard(scanRoot, registry, true);

        assertEquals(1, result.exitCode(),
                "guard must exit non-zero when a blocked token is present; output=" + result.output());
        assertTrue(result.output().contains("\"leaked\": true"),
                "JSON report must flag the leak; output=" + result.output());
        assertTrue(result.output().contains(digest.substring(0, 12)),
                "report must include the hash prefix; output=" + result.output());
        assertTrue(result.output().contains("Leaking.java"),
                "report must name the offending file path; output=" + result.output());
        assertFalse(result.output().contains(blockedToken),
                "report must never echo the plaintext blocked token; output=" + result.output());
    }

    @Test
    @DisplayName("a clean tree yields exit code 0 and zero matches")
    void cleanTreePasses() throws Exception {
        String blockedToken = "Zq" + Long.toHexString(System.nanoTime()) + "Blocked";
        String digest = sha256Hex(blockedToken);

        Path scanRoot = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                scanRoot.resolve("Clean.java"),
                "class Clean {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));

        ProcessResult result = runGuard(scanRoot, registry, true);

        assertEquals(0, result.exitCode(),
                "guard must exit 0 on a clean tree; output=" + result.output());
        assertTrue(result.output().contains("\"leaked\": false"),
                "JSON report must report no leak; output=" + result.output());
        assertTrue(result.output().contains("\"matches\": []"),
                "JSON report must contain an empty match list; output=" + result.output());
    }

    @Test
    @DisplayName("hash comparison is exact: a near-miss digest does not match")
    void nearMissDigestDoesNotMatch() throws Exception {
        String blockedToken = "Zq" + Long.toHexString(System.nanoTime()) + "Blocked";
        String digest = sha256Hex(blockedToken);
        // Flip the last hex character to build a digest that is not the token's.
        char last = digest.charAt(digest.length() - 1);
        char flipped = last == '0' ? '1' : '0';
        String nearMiss = digest.substring(0, digest.length() - 1) + flipped;
        assertNotEquals(digest, nearMiss, "near-miss digest must differ from the real one");

        Path scanRoot = Files.createDirectories(tempDir.resolve("nearmiss"));
        Files.writeString(
                scanRoot.resolve("Harmless.java"),
                "class Harmless {\n    String value = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(nearMiss));

        ProcessResult result = runGuard(scanRoot, registry, true);

        assertEquals(0, result.exitCode(),
                "a near-miss digest must not trigger a leak; output=" + result.output());
    }

    // ------------------------------------------------------------------
    // Unit-level falsification: registry validation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("a registry containing a plaintext entry is rejected with exit code 2")
    void plaintextRegistryEntryIsRejected() throws Exception {
        Path scanRoot = Files.createDirectories(tempDir.resolve("plaintext"));
        Files.writeString(scanRoot.resolve("Anything.java"), "class Anything {}\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistryRaw(tempDir, "{\"blocked_hashes\": [\"not-a-hash\"]}");

        ProcessResult result = runGuard(scanRoot, registry, false);

        assertEquals(2, result.exitCode(),
                "malformed registry must be a usage error (exit 2); output=" + result.output());
        assertTrue(result.output().toLowerCase().contains("sha-256")
                        || result.output().toLowerCase().contains("digest"),
                "error must explain the digest requirement; output=" + result.output());
    }

    @Test
    @DisplayName("a missing registry is a usage error, not a silent pass")
    void missingRegistryIsRejected() throws Exception {
        Path scanRoot = Files.createDirectories(tempDir.resolve("missing"));
        Files.writeString(scanRoot.resolve("Anything.java"), "class Anything {}\n",
                StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("does-not-exist.json");

        ProcessResult result = runGuard(scanRoot, registry, false);

        assertEquals(2, result.exitCode(),
                "missing registry must not be treated as a clean scan; output=" + result.output());
    }

    // ------------------------------------------------------------------
    // End-to-end: the committed repository is clean
    // ------------------------------------------------------------------

    @Test
    @DisplayName("the committed repository passes the guard against the committed registry")
    void committedRepositoryIsClean() throws Exception {
        Path root = repositoryRoot();
        Path registry = root.resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry),
                "committed blocked-hash registry must exist at " + registry);

        ProcessResult result = runGuard(root, registry, true);

        assertEquals(0, result.exitCode(),
                "committed repository must pass the leak guard; output=" + result.output());
        assertTrue(result.output().contains("\"leaked\": false"),
                "committed repository must report no leak; output=" + result.output());
    }
}
