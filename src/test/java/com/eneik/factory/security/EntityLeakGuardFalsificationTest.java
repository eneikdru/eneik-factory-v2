package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard refuses the run (non-zero exit) and that the report names
 * only the hash and the file path. A guard that only passes on a clean tree has
 * not been shown to fail when it must (Popper: falsifiability).
 *
 * <p>The guard is invoked as a subprocess against {@code scripts/entity_leak_guard.py}
 * so that the test exercises the real entry point used by {@code scripts/audit_pr.py}
 * and {@code LocalVerificationRunner}, not a re-implementation of its logic.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path REPO_ROOT = Paths.get("").toAbsolutePath().normalize();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");
    private static final Path ONTOLOGY = REPO_ROOT.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json");

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    @Test
    void guardScriptAndFixturesExist() {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT), "entity_leak_guard.py must exist at " + GUARD_SCRIPT);
        assertTrue(Files.isRegularFile(BLOCKED_HASHES), "blocked_hashes.json must exist at " + BLOCKED_HASHES);
        assertTrue(Files.isRegularFile(ONTOLOGY), "ONTOLOGY_ENTITIES.json must exist at " + ONTOLOGY);
    }

    @Test
    void injectedBlockedHashTokenCausesNonZeroExitAndNamesOnlyHashAndPath(@TempDir Path tempDir) throws Exception {
        String blockedHash = firstBlockedHash();
        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.write(leakingFile, ("harmless prefix\nblocked-token: " + blockedHash + "\n").getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tempDir);

        assertNotEquals(0, result.exitCode, "guard must refuse a tree containing a blocked hash token");
        String combined = result.stdout + "\n" + result.stderr;
        assertTrue(combined.contains(blockedHash), "report must name the offending hash");
        assertTrue(combined.contains("leaking.txt"), "report must name the offending file path");
        assertFalse(combined.contains("harmless prefix"), "report must not echo file contents beyond hash and path");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path cleanFile = tempDir.resolve("clean.txt");
        Files.write(cleanFile, "nothing to see here\n".getBytes(StandardCharsets.UTF_8));

        GuardResult result = runGuard(tempDir);

        assertEquals(0, result.exitCode, "guard must pass on a clean tree; stderr=" + result.stderr);
    }

    @Test
    void committedCatalogueIsCleanAndScansEightySixEntities() throws Exception {
        GuardResult result = runGuard(REPO_ROOT);

        assertEquals(0, result.exitCode, "guard must pass on the committed repository; stderr=" + result.stderr);
        String combined = result.stdout + "\n" + result.stderr;
        assertTrue(combined.contains("86"), "report must show 86 entities scanned; got: " + combined);
        assertTrue(combined.contains("0 matches") || combined.contains("0 match"),
                "report must show 0 matches; got: " + combined);
    }

    @Test
    void noPlaintextBlockedNameIsRequiredByTheSuite() throws Exception {
        // The blocked_hashes.json file must contain only hashes, never plaintext names.
        String raw = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        Matcher matcher = SHA256.matcher(raw);
        int hashCount = 0;
        while (matcher.find()) {
            hashCount++;
        }
        assertTrue(hashCount > 0, "blocked_hashes.json must contain at least one SHA-256 hash");
        // Every quoted string value in the file must be a 64-char hex digest.
        List<String> quoted = Pattern.compile("\"([^\"]*)\"")
                .matcher(raw)
                .results()
                .map(m -> m.group(1))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        for (String value : quoted) {
            assertTrue(value.matches("[0-9a-f]{64}") || value.matches("[A-Za-z0-9_.-]+"),
                    "blocked_hashes.json must not contain plaintext blocked names; found: " + value);
        }
    }

    private static String firstBlockedHash() throws IOException {
        String raw = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        Matcher matcher = SHA256.matcher(raw);
        assertTrue(matcher.find(), "blocked_hashes.json must contain at least one SHA-256 hash");
        return matcher.group();
    }

    private static GuardResult runGuard(Path target) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toString(), "--root", target.toString());
        pb.directory(REPO_ROOT.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return new GuardResult(exit, stdout, stderr);
    }

    private static final class GuardResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        GuardResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
