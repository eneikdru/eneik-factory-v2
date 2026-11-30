package com.eneik.factory.registry;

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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level falsification of the guard's hash comparison and registry
 * validation, exercised through the CLI with a synthetic blocked token.
 *
 * <p>No plaintext blocked name is committed: the token is generated at test
 * time and only its digest is written to the temporary registry.</p>
 */
class EntityLeakGuardUnitTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path repoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.isRegularFile(cwd.resolve(GUARD_SCRIPT))) {
            return cwd;
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.isRegularFile(parent.resolve(GUARD_SCRIPT))) {
            return parent;
        }
        throw new IllegalStateException("cannot locate " + GUARD_SCRIPT);
    }

    private static int runGuard(Path root, Path registry, Path workingDir)
            throws IOException, InterruptedException {
        Path script = repoRoot().resolve(GUARD_SCRIPT);
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", root.toString(),
                "--registry", registry.toString(),
                "--quiet");
        pb.directory(workingDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "leak guard did not finish within 60s");
        return process.exitValue();
    }

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"').append(digests.get(i)).append('"');
        }
        sb.append("]}");
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, sb.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    @Test
    @DisplayName("hash comparison detects an injected blocked token")
    void hashComparisonDetectsInjectedToken(@TempDir Path tempDir) throws Exception {
        String token = "InjectedLeakToken" + System.nanoTime();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("a.txt"), token + "\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        assertEquals(1, runGuard(tree, registry, tempDir));
    }

    @Test
    @DisplayName("a non-matching digest does not trigger a false positive")
    void nonMatchingDigestDoesNotTriggerFalsePositive(@TempDir Path tempDir) throws Exception {
        String token = "InjectedLeakToken" + System.nanoTime();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("a.txt"), "unrelated content\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of(digest));
        assertEquals(0, runGuard(tree, registry, tempDir));
    }

    @Test
    @DisplayName("registry validation rejects a non-hex entry")
    void registryValidationRejectsNonHexEntry(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("a.txt"), "clean\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\": [\"zzzz\"]}", StandardCharsets.UTF_8);

        assertEquals(2, runGuard(tree, registry, tempDir));
    }

    @Test
    @DisplayName("registry validation rejects a short hex entry")
    void registryValidationRejectsShortHexEntry(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("a.txt"), "clean\n", StandardCharsets.UTF_8);

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\": [\"abc123\"]}", StandardCharsets.UTF_8);

        assertEquals(2, runGuard(tree, registry, tempDir));
    }

    @Test
    @DisplayName("empty registry yields a clean pass")
    void emptyRegistryYieldsCleanPass(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("a.txt"), "clean\n", StandardCharsets.UTF_8);

        Path registry = writeRegistry(tempDir, List.of());
        assertEquals(0, runGuard(tree, registry, tempDir));
    }

    @Test
    @DisplayName("sha256 helper is deterministic and distinct for distinct inputs")
    void sha256HelperIsDeterministic() {
        String a = sha256Hex("alpha");
        String b = sha256Hex("alpha");
        String c = sha256Hex("beta");
        assertEquals(a, b);
        assertNotEquals(a, c);
        assertEquals(64, a.length());
        assertFalse(a.isEmpty());
    }
}
