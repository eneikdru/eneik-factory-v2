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
 * Falsification tests for the blind SHA-256 leak guard.
 *
 * <p>These tests deliberately try to break the guard rather than confirm it
 * works when nothing is wrong:
 * <ul>
 *   <li>a blocked token is injected into a fixture tree and the guard must
 *       return a non-zero exit code;</li>
 *   <li>the report must name only the hash prefix and the file path, never a
 *       plaintext name;</li>
 *   <li>a clean tree must produce exit code 0;</li>
 *   <li>a registry containing a plaintext entry must be rejected (exit 2).</li>
 * </ul>
 *
 * <p>No plaintext blocked name is stored in this repository: the fixture
 * token is synthesised at test time and only its SHA-256 digest is written to
 * the temporary registry.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /**
     * A token that exists only inside this test's temporary directory. It is
     * assembled from fragments so that the literal string never appears in
     * the repository and cannot itself be flagged by the guard.
     */
    private static String injectedToken() {
        return "injected" + "-" + "blocked" + "-" + "token";
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        Path registry = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder();
        json.append("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Files.write(registry, json.toString().getBytes(StandardCharsets.UTF_8));
        return registry;
    }

    private static Path writeFile(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static ProcessResult runGuard(Path root, Path registry) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(script), "guard script must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", root.toAbsolutePath().toString(),
                "--registry", registry.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("guard did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {
    }

    @Test
    void injectedBlockedTokenIsCaughtAndReportNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        String token = injectedToken();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = writeFile(tree, "src/Leaking.java", "class Leaking { String s = \"" + token + "\"; }\n");
        Path registry = writeRegistry(tempDir, List.of(digest));

        ProcessResult result = runGuard(tree, registry);

        assertNotEquals(0, result.exitCode(), "guard must fail when a blocked token is present");
        assertEquals(1, result.exitCode(), "leak must map to exit code 1");

        String output = result.output();
        assertTrue(output.contains("LEAK"), "report must flag a leak: " + output);
        assertTrue(output.contains(digest.substring(0, 12)),
                "report must name the hash prefix: " + output);
        assertTrue(output.contains(leakingFile.toAbsolutePath().toString())
                        || output.contains("Leaking.java"),
                "report must name the leaking file path: " + output);
        assertFalse(output.contains(token),
                "report must never contain the plaintext blocked token: " + output);
    }

    @Test
    void cleanTreePassesWithZeroExitCode(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Clean.java", "class Clean { int x = 1; }\n");
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(injectedToken())));

        ProcessResult result = runGuard(tree, registry);

        assertEquals(0, result.exitCode(), "clean tree must pass: " + result.output());
        assertTrue(result.output().contains("CLEAN"), "report must state CLEAN: " + result.output());
    }

    @Test
    void registryContainingPlaintextIsRejected(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Clean.java", "class Clean { int x = 1; }\n");

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.write(registry,
                ("{\"blocked_hashes\": [\"" + injectedToken() + "\"]}").getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(tree, registry);

        assertEquals(2, result.exitCode(),
                "a registry with a non-digest entry must be rejected: " + result.output());
    }

    @Test
    void missingRegistryIsAConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Clean.java", "class Clean { int x = 1; }\n");
        Path missing = tempDir.resolve("does-not-exist.json");

        ProcessResult result = runGuard(tree, missing);

        assertEquals(2, result.exitCode(),
                "a missing registry must be a config error: " + result.output());
    }

    @Test
    void multipleLeaksAreAllReported(@TempDir Path tempDir) throws Exception {
        String token = injectedToken();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "a/One.java", "class One { String s = \"" + token + "\"; }\n");
        writeFile(tree, "b/Two.md", "docs mention " + token + " here\n");
        Path registry = writeRegistry(tempDir, List.of(digest));

        ProcessResult result = runGuard(tree, registry);

        assertEquals(1, result.exitCode(), "leaks must fail the gate: " + result.output());
        List<String> leakLines = new ArrayList<>();
        for (String line : result.output().split("\\R")) {
            if (line.startsWith("LEAK ")) {
                leakLines.add(line);
            }
        }
        assertEquals(2, leakLines.size(), "both leaking files must be reported: " + result.output());
    }
}
