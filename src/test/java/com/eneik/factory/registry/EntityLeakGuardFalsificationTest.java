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
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind entity leak guard.
 *
 * <p>Popper D008: a gate that has only ever been observed to pass is not
 * evidence that it can fail. Every test here deliberately constructs the
 * condition the gate exists to catch and asserts the gate refuses.</p>
 *
 * <p>No plaintext blocked name is stored in this repository. The blocked
 * token used by the tests is derived at runtime from a fixed seed, so the
 * suite itself can never become the leak it is guarding against.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String AUDIT_SCRIPT = "scripts/audit_pr.py";
    private static final String BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json";
    private static final String ONTOLOGY = "docs/factory-2.0/ONTOLOGY_ENTITIES.json";

    /** Fixed seed: the derived token is reproducible across runs and machines. */
    private static final String SEED = "eneik-falsification-seed-0001";

    private static final int EXPECTED_ENTITY_COUNT = 86;

    @TempDir
    Path tempDir;

    private Path repoRoot;

    @BeforeEach
    void locateRepositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null && !Files.exists(candidate.resolve(GUARD_SCRIPT))) {
            candidate = candidate.getParent();
        }
        assertTrue(candidate != null, "repository root containing " + GUARD_SCRIPT + " must be reachable");
        repoRoot = candidate;
    }

    // ------------------------------------------------------------------
    // Hash comparison unit level
    // ------------------------------------------------------------------

    @Test
    @DisplayName("derived blocked token hashes deterministically and is not present in the tree")
    void derivedTokenIsDeterministicAndAbsentFromRepository() throws Exception {
        String token = deriveToken(SEED);
        String hash = sha256Hex(token);

        assertEquals(hash, sha256Hex(deriveToken(SEED)), "token derivation must be reproducible");
        assertNotEquals(hash, sha256Hex(deriveToken(SEED + "-other")), "distinct seeds must yield distinct hashes");

        // The plaintext token must not exist anywhere in the tracked tree.
        try (Stream<Path> files = Files.walk(repoRoot)) {
            List<Path> hits = new ArrayList<>();
            files.filter(Files::isRegularFile)
                    .filter(p -> !p.toString().contains("/.git/"))
                    .filter(p -> !p.toString().contains("/target/"))
                    .forEach(p -> {
                        try {
                            String content = Files.readString(p, StandardCharsets.UTF_8);
                            if (content.contains(token)) {
                                hits.add(p);
                            }
                        } catch (IOException ignored) {
                            // binary or unreadable file: not a plaintext leak carrier
                        }
                    });
            assertTrue(hits.isEmpty(), "plaintext blocked token must not exist in repository, found in: " + hits);
        }
    }

    @Test
    @DisplayName("guard refuses a seeded leaking tree and reports only hash and file path")
    void guardRefusesInjectedBlockedToken() throws Exception {
        String token = deriveToken(SEED);
        String hash = sha256Hex(token);

        Path leakingTree = tempDir.resolve("leaking-tree");
        Files.createDirectories(leakingTree.resolve("src"));
        Path leakingFile = leakingTree.resolve("src").resolve("leak.txt");
        Files.writeString(leakingFile, "harmless prefix\n" + token + "\nharmless suffix\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runPython(List.of(
                GUARD_SCRIPT,
                "--root", leakingTree.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--report", report.toString()));

        assertNotEquals(0, result.exitCode, "guard must exit non-zero when a blocked token is present");
        assertTrue(Files.exists(report), "guard must write a report on failure");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(hash), "report must name the offending hash");
        assertTrue(reportText.contains("leak.txt"), "report must name the offending file path");
        assertFalse(reportText.contains(token), "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("guard passes a clean tree and scans exactly 86 entities with 0 matches")
    void guardPassesCleanTree() throws Exception {
        Path report = tempDir.resolve("clean-report.json");

        ProcessResult result = runPython(List.of(
                GUARD_SCRIPT,
                "--root", repoRoot.toString(),
                "--blocked-hashes", repoRoot.resolve(BLOCKED_HASHES).toString(),
                "--ontology", repoRoot.resolve(ONTOLOGY).toString(),
                "--report", report.toString()));

        assertEquals(0, result.exitCode, "guard must pass on a clean tree; stderr=" + result.stderr);
        assertTrue(Files.exists(report), "guard must write a report on success");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(String.valueOf(EXPECTED_ENTITY_COUNT)),
                "report must state that " + EXPECTED_ENTITY_COUNT + " entities were scanned");
        assertTrue(reportText.contains("\"matches\": 0") || reportText.contains("\"matches\":0"),
                "report must state 0 matches on a clean tree");
    }

    // ------------------------------------------------------------------
    // Integration level: audit_pr.py must refuse the PR step
    // ------------------------------------------------------------------

    @Test
    @DisplayName("audit_pr.py refuses the PR step on a seeded leaking tree")
    void auditPrRefusesLeakingTree() throws Exception {
        String token = deriveToken(SEED);
        String hash = sha256Hex(token);

        Path leakingTree = tempDir.resolve("audit-leaking-tree");
        Files.createDirectories(leakingTree.resolve("src"));
        Files.writeString(leakingTree.resolve("src").resolve("leak.txt"), token, StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("audit-blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        ProcessResult result = runPython(List.of(
                AUDIT_SCRIPT,
                "--root", leakingTree.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--no-pr"));

        assertNotEquals(0, result.exitCode, "audit_pr.py must exit non-zero when the leak gate fails");
        String combined = (result.stdout + "\n" + result.stderr).toLowerCase(Locale.ROOT);
        assertTrue(combined.contains("leak") || combined.contains("blocked"),
                "audit output must name the failing gate; output=" + combined);
        assertFalse(combined.contains(token), "audit output must never echo the plaintext blocked token");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String deriveToken(String seed) {
        // Deterministic, non-guessable-looking fixture token derived from a fixed seed.
        return "fixture-" + sha256Hex(seed).substring(0, 32);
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
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private ProcessResult runPython(List<String> args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.addAll(args);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("python process timed out: " + command);
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
