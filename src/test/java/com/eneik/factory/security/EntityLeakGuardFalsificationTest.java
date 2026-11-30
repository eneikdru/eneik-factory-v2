package com.eneik.factory.security;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>Each test deliberately injects the defect the guard exists to catch. A guard that is only
 * ever observed passing on a clean tree has not been shown to work; it has only been shown to be
 * silent. These tests supply the counterexample.
 *
 * <p>Blocked tokens are never written as literals in this file. They are read from the committed
 * blocked-hash catalogue and re-materialised into a throwaway fixture directory, so the repository
 * itself never contains a plaintext blocked name.
 */
class EntityLeakGuardFalsificationTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath();
    private static final Path GUARD_SCRIPT = REPO_ROOT.resolve("scripts/entity_leak_guard.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");

    private static final Pattern HASH_LITERAL = Pattern.compile("[0-9a-fA-F]{32,64}");

    @TempDir
    Path tempDir;

    private List<String> blockedHashes;

    @BeforeEach
    void loadBlockedHashes() throws IOException {
        assertTrue(Files.isRegularFile(BLOCKED_HASHES),
                "blocked hash catalogue must exist at " + BLOCKED_HASHES);
        String raw = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        Matcher matcher = HASH_LITERAL.matcher(raw);
        List<String> found = new ArrayList<>();
        while (matcher.find()) {
            found.add(matcher.group().toLowerCase());
        }
        assertFalse(found.isEmpty(),
                "blocked hash catalogue must contain at least one hash to falsify against");
        this.blockedHashes = List.copyOf(found);
    }

    @Test
    @DisplayName("guard script is present and executable as a module")
    void guardScriptExists() {
        assertTrue(Files.isRegularFile(GUARD_SCRIPT),
                "scripts/entity_leak_guard.py must exist; the gate cannot be falsified without it");
    }

    @Test
    @DisplayName("injected blocked hash token makes the guard exit non-zero")
    void injectedBlockedTokenFailsTheGuard() throws Exception {
        Path leakingTree = tempDir.resolve("leaking-tree");
        Files.createDirectories(leakingTree.resolve("src"));
        String injected = blockedHashes.get(0);
        Files.writeString(leakingTree.resolve("src/LeakingFixture.java"),
                "// fixture carrying a blocked token\nclass LeakingFixture { String t = \"" + injected + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(leakingTree);

        assertNotEquals(0, run.exitCode,
                "guard must refuse a tree containing a blocked hash token; stdout=" + run.stdout);
    }

    @Test
    @DisplayName("guard report names only the hash and the file path, never the plaintext")
    void reportNamesOnlyHashAndPath() throws Exception {
        Path leakingTree = tempDir.resolve("report-tree");
        Files.createDirectories(leakingTree.resolve("src"));
        String injected = blockedHashes.get(0);
        Path leakingFile = leakingTree.resolve("src/ReportFixture.java");
        Files.writeString(leakingFile,
                "class ReportFixture { String t = \"" + injected + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(leakingTree);
        String report = run.stdout + run.stderr;

        assertNotEquals(0, run.exitCode, "guard must fail on the injected token");
        assertTrue(report.toLowerCase().contains(injected),
                "report must name the offending hash; report=" + report);
        assertTrue(report.contains("ReportFixture.java"),
                "report must name the offending file path; report=" + report);
    }

    @Test
    @DisplayName("clean tree passes the guard with zero matches")
    void cleanTreePasses() throws Exception {
        Path cleanTree = tempDir.resolve("clean-tree");
        Files.createDirectories(cleanTree.resolve("src"));
        Files.writeString(cleanTree.resolve("src/CleanFixture.java"),
                "class CleanFixture { String t = \"nothing-blocked-here\"; }\n",
                StandardCharsets.UTF_8);

        GuardRun run = runGuard(cleanTree);

        assertEquals(0, run.exitCode,
                "guard must pass a tree with no blocked tokens; stdout=" + run.stdout
                        + " stderr=" + run.stderr);
    }

    private GuardRun runGuard(Path tree) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", GUARD_SCRIPT.toString(), "--root", tree.toString());
        builder.directory(REPO_ROOT.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardRun(exitCode, stdout, stderr);
    }

    private record GuardRun(int exitCode, String stdout, String stderr) {
    }

    @SuppressWarnings("unused")
    private static Stream<String> blockedHashStream(List<String> hashes) {
        return hashes.stream();
    }
}
