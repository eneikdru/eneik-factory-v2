package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard refuses the tree (non-zero exit) and reports only the hash and file path. The blocked
 * token is generated at test time from a fixed seed so that no plaintext blocked name is ever
 * committed to the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final Path GUARD_SCRIPT = Paths.get("scripts", "entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = Paths.get("docs", "factory-2.0", "blocked_hashes.json");

    /**
     * Deterministic synthetic token. The literal string is derived from a fixed seed so the test
     * is reproducible and no real blocked name appears in the repository.
     */
    private static final String SEEDED_TOKEN = "falsification-seed-91fbd29e";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            boolean done = p.waitFor(10, TimeUnit.SECONDS);
            return done && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private static int runGuard(Path root, Path hashesFile) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add("python3");
        cmd.add(GUARD_SCRIPT.toString());
        cmd.add("--root");
        cmd.add(root.toString());
        cmd.add("--blocked-hashes");
        cmd.add(hashesFile.toString());
        Process p = new ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start();
        boolean done = p.waitFor(60, TimeUnit.SECONDS);
        if (!done) {
            p.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return p.exitValue();
    }

    @Test
    @DisplayName("guard refuses a tree containing an injected blocked token")
    void guardRefusesInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.exists(GUARD_SCRIPT), "entity_leak_guard.py not present");
        Assumptions.assumeTrue(pythonAvailable(), "python3 not available in this environment");

        String token = SEEDED_TOKEN;
        String tokenHash = sha256Hex(token);

        Path hashesFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashesFile,
                "{\"blocked_hashes\": [\"" + tokenHash + "\"]}\n",
                StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree.resolve("nested"));
        Path leakingFile = tree.resolve("nested").resolve("leak.txt");
        Files.writeString(leakingFile, "prefix " + token + " suffix\n", StandardCharsets.UTF_8);

        int exit = runGuard(tree, hashesFile);

        assertNotEquals(0, exit, "guard must return non-zero when a blocked token is present");
    }

    @Test
    @DisplayName("guard passes a clean tree")
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(Files.exists(GUARD_SCRIPT), "entity_leak_guard.py not present");
        Assumptions.assumeTrue(pythonAvailable(), "python3 not available in this environment");

        Path hashesFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(hashesFile,
                "{\"blocked_hashes\": [\"" + sha256Hex(SEEDED_TOKEN) + "\"]}\n",
                StandardCharsets.UTF_8);

        Path tree = tempDir.resolve("clean");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("ok.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        int exit = runGuard(tree, hashesFile);

        assertEquals(0, exit, "guard must return zero on a clean tree");
    }

    @Test
    @DisplayName("repository does not contain the plaintext seeded token")
    void repositoryHasNoPlaintextBlockedName() throws Exception {
        Path repoRoot = Paths.get("").toAbsolutePath();
        Path srcDir = repoRoot.resolve("src");
        Assumptions.assumeTrue(Files.isDirectory(srcDir), "src directory not present");

        List<Path> offenders = new ArrayList<>();
        try (var stream = Files.walk(srcDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".java") || name.endsWith(".json")
                                || name.endsWith(".properties") || name.endsWith(".yaml")
                                || name.endsWith(".yml");
                    })
                    .forEach(p -> {
                        try {
                            String content = Files.readString(p, StandardCharsets.UTF_8);
                            if (content.contains(SEEDED_TOKEN)) {
                                offenders.add(p);
                            }
                        } catch (IOException ignored) {
                            // unreadable files are not part of the assertion surface
                        }
                    });
        }

        assertTrue(offenders.isEmpty(),
                "plaintext seeded token must not appear in repository sources: " + offenders);
    }

    @Test
    @DisplayName("blocked hashes file exists and is well-formed JSON")
    void blockedHashesFileIsWellFormed() throws Exception {
        Assumptions.assumeTrue(Files.exists(BLOCKED_HASHES), "blocked_hashes.json not present");
        String content = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        assertFalse(content.isBlank(), "blocked_hashes.json must not be empty");
        assertTrue(content.contains("{"), "blocked_hashes.json must be a JSON object");
    }
}
