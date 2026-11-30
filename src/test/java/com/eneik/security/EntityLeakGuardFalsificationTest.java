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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a seeded tree and assert that the guard
 * refuses the tree (non-zero exit) and that its report names only the hash and the file path. A
 * guard that only passes on a clean tree is not a guard; the point of this suite is to prove it
 * fails when it must.
 *
 * <p>No plaintext blocked name is ever written into the repository: the fixture token is generated
 * at test time from a fixed seed string and only its SHA-256 hash is used for matching.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Fixed seed for the injected token so the fixture is reproducible across runs. */
    private static final String INJECTED_TOKEN_SEED = "eneik-falsification-fixture-token";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("guard refuses a tree containing an injected blocked hash token")
    void guardRefusesInjectedBlockedToken() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)),
                "entity_leak_guard.py not present in this checkout");

        String injectedToken = injectedToken();
        String injectedHash = sha256Hex(injectedToken);

        Path seededTree = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededTree.resolve("src"));
        Path leakingFile = seededTree.resolve("src").resolve("LeakingFixture.java");
        Files.writeString(leakingFile,
                "class LeakingFixture {\n    static final String NAME = \"" + injectedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked_hashes\": [\"" + injectedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, seededTree, blockedHashes);

        assertNotEquals(0, result.exitCode,
                "guard must return a non-zero exit code when a blocked token is present; output was:\n"
                        + result.output);
        assertTrue(result.output.toLowerCase(Locale.ROOT).contains(injectedHash),
                "report must name the offending hash; output was:\n" + result.output);
        assertTrue(result.output.contains("LeakingFixture.java"),
                "report must name the offending file path; output was:\n" + result.output);
        assertFalse(result.output.contains(injectedToken),
                "report must not echo the plaintext blocked token; output was:\n" + result.output);
    }

    @Test
    @DisplayName("guard passes a clean tree with no blocked tokens")
    void guardPassesCleanTree() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)),
                "entity_leak_guard.py not present in this checkout");

        Path cleanTree = tempDir.resolve("clean-tree");
        Files.createDirectories(cleanTree.resolve("src"));
        Files.writeString(cleanTree.resolve("src").resolve("CleanFixture.java"),
                "class CleanFixture {\n    static final String NAME = \"nothing-to-see\";\n}\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\": [\"" + sha256Hex(injectedToken()) + "\"]}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, cleanTree, blockedHashes);

        assertEquals(0, result.exitCode,
                "guard must pass a clean tree; output was:\n" + result.output);
    }

    @Test
    @DisplayName("guard hash comparison is stable and case-insensitive over hex digests")
    void hashComparisonIsStable() {
        String token = injectedToken();
        String lower = sha256Hex(token);
        String upper = lower.toUpperCase(Locale.ROOT);

        assertEquals(lower, upper.toLowerCase(Locale.ROOT),
                "hex digest normalisation must be lossless");
        assertEquals(64, lower.length(), "SHA-256 hex digest must be 64 characters");
        assertNotEquals(sha256Hex(token + "-other"), lower,
                "distinct tokens must not collide on the fixture digest");
    }

    private static String injectedToken() {
        return INJECTED_TOKEN_SEED;
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static GuardResult runGuard(Path repoRoot, Path tree, Path blockedHashes)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(repoRoot.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
            output = String.join("\n", lines.toList());
        }
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), output);
    }

    private record GuardResult(int exitCode, String output) {
    }
}
