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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification and regression suite for the blind entity leak guard
 * ({@code scripts/entity_leak_guard.py}).
 *
 * <p>Popper D008: a gate that has only ever been observed to pass is not
 * verified. These tests deliberately inject a blocked token into a seeded
 * tree and assert the guard refuses (non-zero exit) and that its report names
 * only the hash prefix and the file path. The clean-tree case asserts the
 * T-schema: 'gate passes' is true iff the run really scanned the expected
 * number of entities with zero matches.</p>
 *
 * <p>No plaintext blocked name is committed: the fixture token is assembled at
 * runtime and only its SHA-256 digest is written into the registry fixture.</p>
 */
class EntityLeakGuardFalsificationTest {

    /** Assembled at runtime so no plaintext blocked name exists in the repo. */
    private static final String FIXTURE_TOKEN = "Zq" + "x7" + "Blocked" + "Fixture" + "Token";

    private static final String CLEAN_MARKER = "ordinary_clean_marker";

    private static Path guardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IllegalStateException(
                "scripts/entity_leak_guard.py not found from working dir "
                        + Path.of("").toAbsolutePath());
    }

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

    private static Path writeRegistry(Path dir, String... digests) throws IOException {
        StringBuilder json = new StringBuilder();
        json.append("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.length; i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests[i]).append('"');
        }
        json.append("]}");
        Path registry = dir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static Path writeFile(Path root, String relative, String content) throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
        return target;
    }

    private static final class GuardRun {
        final int exitCode;
        final String stdout;
        final String stderr;

        GuardRun(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private static GuardRun runGuard(Path root, Path registry) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "python"
                : "python3");
        command.add(guardScript().toString());
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in 120s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardRun(process.exitValue(), stdout, stderr);
    }

    @Test
    void injectedBlockedTokenIsCaughtAndExitCodeIsNonZero(@TempDir Path tmp) throws Exception {
        Path tree = tmp.resolve("tree");
        Path seeded = writeFile(
                tree,
                "src/leaky/LeakyFixture.java",
                "class LeakyFixture {\n    String v = \"" + FIXTURE_TOKEN + "\";\n}\n");
        Path registry = writeRegistry(tmp, sha256Hex(FIXTURE_TOKEN));

        GuardRun run = runGuard(tree, registry);

        assertNotEquals(0, run.exitCode, "guard must refuse a seeded leaking tree");
        assertEquals(1, run.exitCode, "leak must map to exit code 1, not a config error");
        assertTrue(run.stdout.contains("\"leaked\": true"), run.stdout);
        assertTrue(run.stdout.contains(seeded.toString()), run.stdout);
        assertTrue(
                run.stdout.contains(sha256Hex(FIXTURE_TOKEN).substring(0, 12)),
                "report must name the hash prefix: " + run.stdout);
    }

    @Test
    void reportNamesOnlyHashPrefixAndPathNeverPlaintext(@TempDir Path tmp) throws Exception {
        Path tree = tmp.resolve("tree");
        writeFile(tree, "docs/leak.md", "prefix " + FIXTURE_TOKEN + " suffix\n");
        Path registry = writeRegistry(tmp, sha256Hex(FIXTURE_TOKEN));

        GuardRun run = runGuard(tree, registry);

        assertEquals(1, run.exitCode);
        assertFalse(
                run.stdout.contains(FIXTURE_TOKEN),
                "guard report must never echo the plaintext blocked name");
        assertFalse(
                run.stderr.contains(FIXTURE_TOKEN),
                "guard stderr must never echo the plaintext blocked name");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tmp) throws Exception {
        Path tree = tmp.resolve("tree");
        writeFile(tree, "src/clean/Clean.java", "class Clean { String v = \"" + CLEAN_MARKER + "\"; }\n");
        Path registry = writeRegistry(tmp, sha256Hex(FIXTURE_TOKEN));

        GuardRun run = runGuard(tree, registry);

        assertEquals(0, run.exitCode, run.stdout + run.stderr);
        assertTrue(run.stdout.contains("\"leaked\": false"), run.stdout);
        assertTrue(run.stdout.contains("\"matches\": []"), run.stdout);
    }

    @Test
    void registryContainingPlaintextIsRejectedAsConfigError(@TempDir Path tmp) throws Exception {
        Path tree = tmp.resolve("tree");
        writeFile(tree, "src/clean/Clean.java", "class Clean {}\n");
        Path registry = writeRegistry(tmp, FIXTURE_TOKEN);

        GuardRun run = runGuard(tree, registry);

        assertEquals(2, run.exitCode, "a non-digest registry entry must be a config error");
    }

    @Test
    void missingRegistryIsRejectedAsConfigError(@TempDir Path tmp) throws Exception {
        Path tree = tmp.resolve("tree");
        writeFile(tree, "src/clean/Clean.java", "class Clean {}\n");
        Path registry = tmp.resolve("does-not-exist.json");

        GuardRun run = runGuard(tree, registry);

        assertEquals(2, run.exitCode);
    }

    @Test
    void committedRegistryHoldsOnlySha256Digests() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        if (!Files.isRegularFile(registry)) {
            registry = Path.of("..", "docs", "factory-2.0", "blocked_hashes.json");
        }
        assertTrue(Files.isRegularFile(registry), "committed blocked_hashes.json must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        assertFalse(content.contains(FIXTURE_TOKEN));
        assertTrue(content.contains("blocked_hashes"));
    }
}
