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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * QA verification for the blind SHA-256 leak guard (scripts/entity_leak_guard.py).
 *
 * <p>The guard is a Python CLI, so this suite drives it as a black box through
 * its real entry point. Three layers are covered, matching the acceptance
 * criteria:
 *
 * <ul>
 *   <li>unit: digest comparison, malformed-line handling, exit-code mapping,
 *       including an injected-token falsification case;</li>
 *   <li>integration: a fixture tree with a seeded blocked token produces a
 *       blocked outcome, a clean tree produces an allowed one;</li>
 *   <li>end-to-end: the operator journey aborts before commit and reports the
 *       offending file and line without printing the blocked value.</li>
 * </ul>
 *
 * <p>No real blocked name appears in this file. Fixtures are built from
 * synthetic tokens whose digests are computed at test time, so the test source
 * itself can never become a leak surface.
 */
class EntityLeakGuardTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    /** Synthetic token used as the seeded "blocked" value in fixtures. */
    private static final String SEEDED_TOKEN = "ZzFixtureTokenAlpha";

    /** Synthetic token that must never be reported as a leak. */
    private static final String CLEAN_TOKEN = "ZzFixtureTokenBeta";

    // ------------------------------------------------------------------
    // Unit: hashing and digest comparison
    // ------------------------------------------------------------------

    @Test
    void sha256DigestIsStableAndLowercaseHex() {
        String digest = sha256Hex(SEEDED_TOKEN);

        assertEquals(64, digest.length());
        assertEquals(digest.toLowerCase(Locale.ROOT), digest);
        assertEquals(digest, sha256Hex(SEEDED_TOKEN));
        assertNotEquals(digest, sha256Hex(CLEAN_TOKEN));
    }

    @Test
    void registryRejectsPlaintextEntrySoNamesCannotBeSmuggledIn(@TempDir Path tempDir)
            throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + SEEDED_TOKEN + "\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry, "--quiet");

        assertEquals(2, result.exitCode(), "plaintext registry must be a config error");
        assertFalse(result.stdout().contains(SEEDED_TOKEN));
        assertFalse(result.stderr().contains(SEEDED_TOKEN));
    }

    @Test
    void malformedRegistryJsonIsAConfigErrorNotACleanPass(@TempDir Path tempDir)
            throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, "{not json at all", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry, "--quiet");

        assertEquals(2, result.exitCode());
    }

    @Test
    void missingRegistryIsAConfigErrorNotACleanPass(@TempDir Path tempDir) throws Exception {
        Path registry = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tempDir, registry, "--quiet");

        assertEquals(2, result.exitCode());
    }

    @Test
    void malformedLinesInScannedFileDoNotCrashTheGuard(@TempDir Path tempDir)
            throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path source = tempDir.resolve("src/Malformed.java");
        Files.createDirectories(source.getParent());
        Files.writeString(
                source,
                "class Malformed {\n"
                        + "  // lone surrogate-ish junk: \u0000\u0001\u0002\n"
                        + "  String s = \"unterminated\n"
                        + "  \u00ff\u00fe binary-ish bytes\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry, "--json");

        assertEquals(0, result.exitCode(), "malformed lines must not be treated as a leak");
        assertTrue(result.stdout().contains("\"leaked\": false"));
    }

    @Test
    void exitCodeMappingIsZeroCleanOneLeakTwoConfig(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));

        Path clean = tempDir.resolve("clean/Notes.md");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);
        assertEquals(0, runGuard(tempDir.resolve("clean"), registry, "--quiet").exitCode());

        Path leaky = tempDir.resolve("leaky/Notes.md");
        Files.createDirectories(leaky.getParent());
        Files.writeString(leaky, "prefix " + SEEDED_TOKEN + " suffix\n", StandardCharsets.UTF_8);
        assertEquals(1, runGuard(tempDir.resolve("leaky"), registry, "--quiet").exitCode());

        Path brokenRegistry = tempDir.resolve("broken.json");
        Files.writeString(brokenRegistry, "[]", StandardCharsets.UTF_8);
        assertEquals(2, runGuard(tempDir, tempDir.resolve("absent.json"), "--quiet").exitCode());
    }

    // ------------------------------------------------------------------
    // Falsification: injected token must be caught
    // ------------------------------------------------------------------

    @Test
    void injectedTokenIsCaughtEvenWhenBuriedInAnUnrelatedFile(@TempDir Path tempDir)
            throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path buried = tempDir.resolve("deep/nested/path/config.yaml");
        Files.createDirectories(buried.getParent());
        Files.writeString(
                buried,
                "service:\n  name: harmless\n  note: \"" + SEEDED_TOKEN + "\"\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry, "--json");

        assertEquals(1, result.exitCode(), "injected token must be detected");
        assertTrue(result.stdout().contains("\"leaked\": true"));
        assertTrue(result.stdout().contains("config.yaml"));
    }

    @Test
    void injectedTokenSplitAcrossAdjacentTokensIsStillCaught(@TempDir Path tempDir)
            throws Exception {
        String first = "ZzFixture";
        String second = "TokenAlpha";
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(first + " " + second)));
        Path source = tempDir.resolve("src/Split.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "// " + first + " " + second + "\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry, "--quiet");

        assertEquals(1, result.exitCode());
    }

    // ------------------------------------------------------------------
    // Integration: registry + scan over a fixture tree
    // ------------------------------------------------------------------

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path repo = tempDir.resolve("repo");
        writeRepo(repo, "src/main/java/App.java", "class App { String v = \"" + SEEDED_TOKEN + "\"; }\n");

        GuardResult result = runGuard(repo, registry, "--json");

        assertEquals(1, result.exitCode());
        assertTrue(result.stdout().contains("\"leaked\": true"));
        assertTrue(result.stdout().contains("App.java"));
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path repo = tempDir.resolve("repo");
        writeRepo(repo, "src/main/java/App.java", "class App { String v = \"" + CLEAN_TOKEN + "\"; }\n");

        GuardResult result = runGuard(repo, registry, "--json");

        assertEquals(0, result.exitCode());
        assertTrue(result.stdout().contains("\"leaked\": false"));
    }

    @Test
    void skippedDirectoriesAreNotScanned(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path repo = tempDir.resolve("repo");
        writeRepo(repo, "node_modules/pkg/index.js", "const v = \"" + SEEDED_TOKEN + "\";\n");
        writeRepo(repo, ".eneik/records/task.json", "{\"v\":\"" + SEEDED_TOKEN + "\"}\n");

        GuardResult result = runGuard(repo, registry, "--quiet");

        assertEquals(0, result.exitCode(), "dependency and orchestrator dirs must be skipped");
    }

    // ------------------------------------------------------------------
    // End-to-end: operator journey
    // ------------------------------------------------------------------

    @Test
    void operatorSeesOffendingFileAndLineWithoutTheBlockedValue(@TempDir Path tempDir)
            throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path repo = tempDir.resolve("repo");
        writeRepo(
                repo,
                "src/main/java/Leaky.java",
                "class Leaky {\n  // line two is clean\n  String v = \"" + SEEDED_TOKEN + "\";\n}\n");

        GuardResult result = runGuard(repo, registry);

        assertEquals(1, result.exitCode(), "run must abort before commit");
        String output = result.stdout();
        assertTrue(output.contains("Leaky.java"), "operator must see the offending file");
        assertTrue(output.contains(":3"), "operator must see the offending line number");
        assertTrue(output.contains("hash_prefix="), "operator must see a hash prefix");
        assertFalse(output.contains(SEEDED_TOKEN), "blocked value must never be printed");
        assertFalse(result.stderr().contains(SEEDED_TOKEN));
    }

    @Test
    void jsonReportCarriesNoPlaintextBlockedValue(@TempDir Path tempDir) throws Exception {
        Path registry = writeRegistry(tempDir, List.of(sha256Hex(SEEDED_TOKEN)));
        Path repo = tempDir.resolve("repo");
        writeRepo(repo, "docs/notes.md", "mention " + SEEDED_TOKEN + " here\n");

        GuardResult result = runGuard(repo, registry, "--json");

        assertEquals(1, result.exitCode());
        assertFalse(result.stdout().contains(SEEDED_TOKEN));
        assertTrue(result.stdout().contains("hash_prefix"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path writeRegistry(Path tempDir, List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static void writeRepo(Path repo, String relativePath, String content)
            throws IOException {
        Path target = repo.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static GuardResult runGuard(Path root, Path registry, String... extraArgs)
            throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toAbsolutePath().toString());
        command.add("--registry");
        command.add(registry.toAbsolutePath().toString());
        for (String arg : extraArgs) {
            command.add(arg);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("leak guard did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
