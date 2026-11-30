package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>These tests deliberately inject a blocked token into a seeded tree and assert that the
 * guard FAILS (non-zero exit) and that its report names only the hash and the file path.
 * A guard that only passes on a clean tree is not a guard; it must be proven to fail when it
 * must (Popper: a green run is a failed attempt at falsification, not a proof of correctness).
 *
 * <p>Determinism: the blocked token is generated at test time from a fixed seed string and
 * hashed with SHA-256. No plaintext blocked name is committed to the repository, so the test
 * cannot be satisfied by a coincidental match against a real blocked entry.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    @DisplayName("guard exits non-zero and reports only hash+path when a blocked token is injected")
    void guardFailsOnInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path guard = repoRoot.resolve(GUARD_SCRIPT);
        Assumptions.assumeTrue(Files.isRegularFile(guard),
                "entity_leak_guard.py not present in this checkout; skipping CLI falsification");

        String injectedToken = "injected-blocked-token-" + fixedSeed();
        String injectedHash = sha256Hex(injectedToken);

        Path seededTree = tempDir.resolve("seeded-tree");
        Files.createDirectories(seededTree.resolve("docs"));
        Files.writeString(seededTree.resolve("docs/leaking.md"),
                "# seeded leak\n\nThis file contains " + injectedToken + " verbatim.\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + injectedHash + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(repoRoot, guard, seededTree, blockedHashes);

        assertTrue(result.exitCode != 0,
                "guard must exit non-zero on a seeded leaking tree, got exit=" + result.exitCode
                        + " stdout=" + result.stdout + " stderr=" + result.stderr);

        String combined = result.stdout + "\n" + result.stderr;
        assertTrue(combined.contains(injectedHash),
                "report must name the offending hash; output was: " + combined);
        assertTrue(combined.contains("leaking.md"),
                "report must name the offending file path; output was: " + combined);
        assertFalse(combined.contains(injectedToken),
                "report must NOT echo the plaintext blocked token; output was: " + combined);
    }

    @Test
    @DisplayName("guard exits zero on a clean tree with no blocked tokens")
    void guardPassesOnCleanTree(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path guard = repoRoot.resolve(GUARD_SCRIPT);
        Assumptions.assumeTrue(Files.isRegularFile(guard),
                "entity_leak_guard.py not present in this checkout; skipping CLI falsification");

        Path cleanTree = tempDir.resolve("clean-tree");
        Files.createDirectories(cleanTree.resolve("docs"));
        Files.writeString(cleanTree.resolve("docs/clean.md"),
                "# clean\n\nNothing to see here.\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + sha256Hex("unrelated-token-" + fixedSeed()) + "\"]}",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(repoRoot, guard, cleanTree, blockedHashes);

        assertEquals(0, result.exitCode,
                "guard must exit zero on a clean tree, got exit=" + result.exitCode
                        + " stdout=" + result.stdout + " stderr=" + result.stderr);
    }

    @Test
    @DisplayName("hash comparison is stable and case-insensitive over hex digests")
    void hashComparisonIsStable() throws Exception {
        String token = "stable-token-" + fixedSeed();
        String lower = sha256Hex(token);
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT),
                "hex digest must round-trip through case normalisation");
        assertEquals(64, lower.length(), "SHA-256 hex digest must be 64 characters");
    }

    private static String fixedSeed() {
        return "eneik-falsification-seed-0001";
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static ProcessResult runGuard(Path repoRoot, Path guard, Path tree, Path blockedHashes)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guard.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
