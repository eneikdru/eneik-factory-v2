package com.eneik.security;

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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind SHA-256 entity leak guard.
 *
 * <p>Popper D008: a guard that only ever runs against a clean tree is not proven
 * to guard anything. These tests deliberately inject a blocked token into a
 * seeded tree and assert that the gate refuses (non-zero exit) and that the
 * report names only the hash prefix and the file path, never the plaintext.
 *
 * <p>The blocked token is generated inside the test and only its SHA-256 digest
 * is written to the temporary registry, so no plaintext blocked name is ever
 * committed to the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** A token that is guaranteed not to appear anywhere in the repository. */
    private static final String INJECTED_BLOCKED_TOKEN = "Zq7InjectedBlockedTokenXy9";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = root.resolve("leaking.py");
        Files.writeString(
                leakingFile,
                "# fixture\nvalue = \"" + INJECTED_BLOCKED_TOKEN + "\"\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(sha256Hex(INJECTED_BLOCKED_TOKEN));

        ProcessResult result = runGuard(root, registry, "--json");

        assertEquals(1, result.exitCode, "guard must refuse a tree containing a blocked token");
        assertTrue(result.stdout.contains("\"leaked\": true"),
                "JSON report must record the leak: " + result.stdout);
        assertTrue(result.stdout.contains("leaking.py"),
                "report must name the leaking file path: " + result.stdout);
        assertTrue(result.stdout.contains(sha256Hex(INJECTED_BLOCKED_TOKEN).substring(0, 12)),
                "report must name the hash prefix: " + result.stdout);
        assertFalse(result.stdout.contains(INJECTED_BLOCKED_TOKEN),
                "report must never contain the plaintext blocked token");
        assertFalse(result.stderr.contains(INJECTED_BLOCKED_TOKEN),
                "stderr must never contain the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExitCode() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(root.resolve("clean.py"), "value = 1\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(sha256Hex(INJECTED_BLOCKED_TOKEN));

        ProcessResult result = runGuard(root, registry, "--json");

        assertEquals(0, result.exitCode, "clean tree must pass: " + result.stdout + result.stderr);
        assertTrue(result.stdout.contains("\"leaked\": false"),
                "clean report must record no leak: " + result.stdout);
        assertTrue(result.stdout.contains("\"files_scanned\": 1"),
                "clean report must count the scanned file: " + result.stdout);
    }

    @Test
    void plaintextRegistryEntryIsRejectedWithConfigurationExitCode() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("plaintext"));
        Files.writeString(root.resolve("clean.py"), "value = 1\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("plaintext_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + INJECTED_BLOCKED_TOKEN + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(root, registry, "--quiet");

        assertEquals(2, result.exitCode,
                "a registry holding a plaintext entry must be a configuration error");
        assertFalse(result.stderr.contains(INJECTED_BLOCKED_TOKEN),
                "the guard must not echo the rejected plaintext entry");
    }

    @Test
    void missingRegistryIsAConfigurationError() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("noregistry"));
        Files.writeString(root.resolve("clean.py"), "value = 1\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(root, tempDir.resolve("does-not-exist.json"), "--quiet");

        assertEquals(2, result.exitCode, "a missing registry must fail loudly, never silently pass");
    }

    @Test
    void adjacentTokenPairMatchesSeparatedBlockedName() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("pair"));
        Files.writeString(
                root.resolve("pair.md"),
                "the " + INJECTED_BLOCKED_TOKEN + " appears here\n",
                StandardCharsets.UTF_8);

        Path registry = writeRegistry(sha256Hex(INJECTED_BLOCKED_TOKEN));

        ProcessResult result = runGuard(root, registry, "--json");

        assertEquals(1, result.exitCode, "a single-token blocked name must be caught inside prose");
        assertTrue(result.stdout.contains("\"leaked\": true"),
                "prose surface must be scanned: " + result.stdout);
    }

    @Test
    void sha256HelperIsStableAndDistinct() {
        String first = sha256Hex(INJECTED_BLOCKED_TOKEN);
        String second = sha256Hex(INJECTED_BLOCKED_TOKEN);
        assertEquals(first, second, "hashing must be deterministic");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
        assertNotEquals(first, sha256Hex(INJECTED_BLOCKED_TOKEN + "x"),
                "distinct inputs must yield distinct digests");
    }

    private Path writeRegistry(String... digests) throws IOException {
        List<String> quoted = new ArrayList<>();
        for (String digest : digests) {
            quoted.add("\"" + digest + "\"");
        }
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [" + String.join(",", quoted) + "]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private static ProcessResult runGuard(Path root, Path registry, String... extraArgs) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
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

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
