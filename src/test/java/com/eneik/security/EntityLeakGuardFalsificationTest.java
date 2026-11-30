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
 * Falsification tests for {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard is exercised as a real subprocess so the exit code - the actual
 * gate - is what is asserted. Fixtures derive the blocked digest at runtime
 * from a locally generated token, so no plaintext blocked name is ever stored
 * in the repository (BARCAN-TAG-06, Tarski T-schema: PASS means the condition
 * really held in a real run, not that a mock said so).
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_RELATIVE = "scripts/entity_leak_guard.py";

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_RELATIVE))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing " + GUARD_RELATIVE);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }

    private static Path writeRegistry(Path dir, List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static Path writeFile(Path dir, String relative, String content) throws IOException {
        Path target = dir.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
        return target;
    }

    private static final class Run {
        final int exitCode;
        final String stdout;
        final String stderr;

        Run(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private static Run runGuard(Path root, Path registry) throws IOException, InterruptedException {
        Path guard = repositoryRoot().resolve(GUARD_RELATIVE);
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guard.toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repositoryRoot().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new Run(process.exitValue(), stdout, stderr);
    }

    @Test
    void injectedBlockedTokenIsDetectedWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        String token = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Leaking.java", "class Leaking { String s = \"" + token + "\"; }\n");
        Path registry = writeRegistry(tempDir, List.of(digest));

        Run run = runGuard(tree, registry);

        assertEquals(1, run.exitCode, () -> "guard must exit 1 on a leak; stdout=" + run.stdout + " stderr=" + run.stderr);
        assertTrue(run.stdout.contains("LEAK"), () -> "report must name the leak; got: " + run.stdout);
        assertTrue(run.stdout.contains(digest.substring(0, 12)),
                () -> "report must include the hash prefix; got: " + run.stdout);
        assertTrue(run.stdout.contains("Leaking.java"),
                () -> "report must include the file path; got: " + run.stdout);
        assertFalse(run.stdout.contains(token),
                "report must never print the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroExit(@TempDir Path tempDir) throws Exception {
        String token = "injected-blocked-token-" + System.nanoTime();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Clean.java", "class Clean { int x = 1; }\n");
        Path registry = writeRegistry(tempDir, List.of(digest));

        Run run = runGuard(tree, registry);

        assertEquals(0, run.exitCode, () -> "guard must exit 0 on a clean tree; stdout=" + run.stdout + " stderr=" + run.stderr);
        assertTrue(run.stdout.contains("CLEAN"), () -> "report must state CLEAN; got: " + run.stdout);
    }

    @Test
    void plaintextRegistryEntryIsRejectedWithConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Clean.java", "class Clean { int x = 1; }\n");

        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\"blocked_hashes\": [\"some-plaintext-name\"]}", StandardCharsets.UTF_8);

        Run run = runGuard(tree, registry);

        assertEquals(2, run.exitCode,
                () -> "a registry containing plaintext must be refused with exit 2; stdout=" + run.stdout + " stderr=" + run.stderr);
        assertTrue(run.stderr.contains("SHA-256"),
                () -> "error must explain the digest requirement; got: " + run.stderr);
    }

    @Test
    void missingRegistryIsRejectedWithConfigError(@TempDir Path tempDir) throws Exception {
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "src/Clean.java", "class Clean { int x = 1; }\n");
        Path registry = tempDir.resolve("does-not-exist.json");

        Run run = runGuard(tree, registry);

        assertEquals(2, run.exitCode, () -> "a missing registry must be refused with exit 2; stderr=" + run.stderr);
    }

    @Test
    void adjacentTokenPairIsMatched(@TempDir Path tempDir) throws Exception {
        String token = "adjacent pair " + System.nanoTime();
        String digest = sha256Hex(token);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        writeFile(tree, "docs/notes.md", "the " + token + " appears here\n");
        Path registry = writeRegistry(tempDir, List.of(digest));

        Run run = runGuard(tree, registry);

        assertEquals(1, run.exitCode,
                () -> "a blocked name containing a space must still be matched; stdout=" + run.stdout);
        assertNotEquals(-1, run.stdout.indexOf("LEAK"), "report must contain a LEAK line");
    }
}
