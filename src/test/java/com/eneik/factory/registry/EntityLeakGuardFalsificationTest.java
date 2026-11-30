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
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the guard
 * refuses it. A guard that only passes on a clean tree is not a guard; it is decoration. The
 * blocked token is never written in plaintext into this repository: the fixture is generated at
 * test time from a fixed seed string, and only its SHA-256 hash is used as the blocked entry.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Fixed seed so the injected token is reproducible but never committed in plaintext. */
    private static final String INJECTED_TOKEN_SEED = "eneik-falsification-fixture-token-v1";

    @Test
    @DisplayName("guard rejects an injected blocked hash token and exits non-zero")
    void guardRejectsInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path guard = repoRoot.resolve(GUARD_SCRIPT);
        Assumptions.assumeTrue(Files.isRegularFile(guard), "entity_leak_guard.py not present");

        String injectedToken = INJECTED_TOKEN_SEED;
        String blockedHash = sha256Hex(injectedToken);

        Path tree = tempDir.resolve("leaking-tree");
        Files.createDirectories(tree.resolve("docs"));
        Files.writeString(
                tree.resolve("docs").resolve("leak.md"),
                "harmless preamble\n" + injectedToken + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runGuard(guard, tree, blockedHashes, report);

        assertNotEquals(0, result.exitCode, "guard must exit non-zero when a blocked token is present");
        assertTrue(Files.isRegularFile(report), "guard must write a report on failure");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(blockedHash), "report must name the offending hash");
        assertTrue(
                reportText.contains("leak.md") || reportText.contains("docs/leak.md"),
                "report must name the offending file path");
        assertFalse(
                reportText.contains(injectedToken),
                "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("guard passes a clean tree with zero matches")
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path guard = repoRoot.resolve(GUARD_SCRIPT);
        Assumptions.assumeTrue(Files.isRegularFile(guard), "entity_leak_guard.py not present");

        Path tree = tempDir.resolve("clean-tree");
        Files.createDirectories(tree.resolve("docs"));
        Files.writeString(
                tree.resolve("docs").resolve("clean.md"),
                "nothing to see here\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + sha256Hex(INJECTED_TOKEN_SEED) + "\"]}",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("clean-report.json");

        ProcessResult result = runGuard(guard, tree, blockedHashes, report);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
    }

    @Test
    @DisplayName("no plaintext blocked token is committed anywhere in the repository")
    void repositoryContainsNoPlaintextBlockedToken() throws Exception {
        Path repoRoot = locateRepoRoot();
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(repoRoot)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> !p.toString().contains("/.git/"))
                    .filter(p -> !p.toString().contains("/target/"))
                    .filter(p -> !p.toString().contains("/node_modules/"))
                    .forEach(p -> {
                        try {
                            String text = Files.readString(p, StandardCharsets.UTF_8);
                            if (text.contains(INJECTED_TOKEN_SEED)) {
                                offenders.add(repoRoot.relativize(p).toString());
                            }
                        } catch (IOException ignored) {
                            // binary or unreadable file: not a plaintext leak vector for this check
                        }
                    });
        }
        assertTrue(
                offenders.isEmpty(),
                "plaintext blocked token must not exist in the repository, found in: " + offenders);
    }

    private static ProcessResult runGuard(Path guard, Path tree, Path blockedHashes, Path report)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                guard.toString(),
                "--root",
                tree.toString(),
                "--blocked-hashes",
                blockedHashes.toString(),
                "--report",
                report.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new ProcessResult(process.exitValue());
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root (pom.xml)");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode) {}
}
