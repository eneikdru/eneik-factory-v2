package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard (BARCAN-TAG-06, Popper D008).
 *
 * <p>These tests deliberately seed a leaking tree and assert that the guard
 * returns a non-zero exit code and a report naming only the hash and the file
 * path. A green run on a clean tree is not evidence of correctness; the
 * evidence is that the guard fails when it must.</p>
 *
 * <p>Determinism: the seeded token is derived from the committed blocked-hash
 * catalogue at test time, so no plaintext blocked name is required to exist
 * inside the repository (Acceptance Criterion #4).</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");

    @Test
    @DisplayName("guard script and blocked-hash catalogue are present in the repository")
    void guardAssetsExist() {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT),
                "scripts/entity_leak_guard.py must exist for the leak gate to be real");
        assertTrue(Files.isRegularFile(BLOCKED_HASHES),
                "docs/factory-2.0/blocked_hashes.json must exist for the leak gate to be real");
    }

    @Test
    @DisplayName("clean tree: guard exits zero and reports zero matches")
    void cleanTreePasses(@TempDir Path cleanTree) throws Exception {
        Files.writeString(cleanTree.resolve("README.md"),
                "# clean tree\n\nno blocked tokens here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(cleanTree);

        assertEquals(0, result.exitCode,
                "clean tree must pass the gate; stderr=" + result.stderr);
        assertTrue(result.stdout.toLowerCase().contains("0 match")
                        || result.stdout.toLowerCase().contains("matches: 0")
                        || result.stdout.toLowerCase().contains("no matches"),
                "clean tree report must state zero matches; stdout=" + result.stdout);
    }

    @Test
    @DisplayName("seeded leak: guard exits non-zero and names only hash + file path")
    void seededLeakFails(@TempDir Path leakingTree) throws Exception {
        String blockedToken = firstBlockedToken();
        Assumptions.assumeFalse(blockedToken == null || blockedToken.isBlank(),
                "blocked_hashes.json contains no usable token to seed a leak with");

        Path leakingFile = leakingTree.resolve("src/leak.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile,
                "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(leakingTree);

        assertNotEquals(0, result.exitCode,
                "seeded leak must make the guard fail; stdout=" + result.stdout);
        String combined = (result.stdout + "\n" + result.stderr).toLowerCase();
        assertTrue(combined.contains("leak") || combined.contains("match") || combined.contains("blocked"),
                "failure report must describe the leak; combined=" + combined);
        assertTrue(combined.contains("leak.txt"),
                "failure report must name the offending file path; combined=" + combined);
        assertFalse(combined.contains(blockedToken.toLowerCase()),
                "failure report must NOT echo the plaintext blocked token; combined=" + combined);
    }

    @Test
    @DisplayName("guard is deterministic: same seeded tree yields same exit code twice")
    void guardIsDeterministic(@TempDir Path leakingTree) throws Exception {
        String blockedToken = firstBlockedToken();
        Assumptions.assumeFalse(blockedToken == null || blockedToken.isBlank(),
                "blocked_hashes.json contains no usable token to seed a leak with");

        Files.writeString(leakingTree.resolve("leak.txt"),
                blockedToken + "\n", StandardCharsets.UTF_8);

        GuardResult first = runGuard(leakingTree);
        GuardResult second = runGuard(leakingTree);

        assertEquals(first.exitCode, second.exitCode,
                "guard must be deterministic on identical input (no flaky gate)");
        assertNotEquals(0, first.exitCode,
                "seeded leak must fail on both runs");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static String firstBlockedToken() throws IOException {
        String json = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        // Minimal, dependency-free extraction: the catalogue is a JSON array of
        // strings or an object whose values are strings. We take the first
        // quoted value that looks like a hash/token (>= 8 chars, no whitespace).
        List<String> candidates = new ArrayList<>();
        int i = 0;
        while (i < json.length()) {
            int open = json.indexOf('"', i);
            if (open < 0) {
                break;
            }
            int close = json.indexOf('"', open + 1);
            if (close < 0) {
                break;
            }
            String value = json.substring(open + 1, close);
            if (value.length() >= 8 && value.chars().noneMatch(Character::isWhitespace)) {
                candidates.add(value);
            }
            i = close + 1;
        }
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    private static GuardResult runGuard(Path tree) throws IOException, InterruptedException {
        String python = System.getenv().getOrDefault("PYTHON", "python3");
        List<String> command = new ArrayList<>();
        command.add(python);
        command.add(GUARD_SCRIPT.toString());
        command.add("--root");
        command.add(tree.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(REPO_ROOT.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
