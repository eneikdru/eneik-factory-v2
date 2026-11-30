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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for {@code scripts/entity_leak_guard.py}.
 *
 * <p>Popper D008: a gate that has only ever been observed to pass is not
 * evidence that it can fail. Every test here deliberately constructs the
 * condition the guard exists to catch and asserts the guard refuses.
 *
 * <p>No plaintext blocked name is committed: the fixture token is assembled at
 * runtime and only its SHA-256 digest is written to the registry, mirroring the
 * guard's own blind-by-construction contract.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_RELATIVE = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    private Path repoRoot;
    private Path guardScript;

    @BeforeEach
    void locateGuard() {
        repoRoot = locateRepositoryRoot();
        guardScript = repoRoot.resolve(GUARD_RELATIVE);
        Assumptions.assumeTrue(
                Files.isRegularFile(guardScript),
                "entity_leak_guard.py not present in this checkout");
    }

    // ------------------------------------------------------------------
    // Unit-level: hash comparison and registry validation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("registry rejects a plaintext entry instead of silently loading it")
    void registryRejectsPlaintextEntry() throws Exception {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-digest\"]}",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(2, result.exitCode,
                "a registry that may contain plaintext must be a config error, not a pass");
        assertTrue(result.stderr.contains("SHA-256"),
                "stderr must explain the digest requirement, was: " + result.stderr);
    }

    @Test
    @DisplayName("registry rejects a missing file with a non-zero config exit")
    void registryRejectsMissingFile() throws Exception {
        Path missing = tempDir.resolve("does-not-exist.json");

        GuardResult result = runGuard(tempDir, missing);

        assertEquals(2, result.exitCode, "missing registry must not be treated as clean");
    }

    @Test
    @DisplayName("hash comparison matches a blocked digest and reports only hash prefix and path")
    void hashComparisonReportsOnlyHashAndPath() throws Exception {
        String blockedToken = fixtureToken();
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path leakingFile = tempDir.resolve("src/Leaking.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "class Leaking { String value = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(1, result.exitCode, "an injected blocked token must fail the gate");
        assertTrue(result.stdout.contains("LEAK"),
                "report must name the leak, was: " + result.stdout);
        assertTrue(result.stdout.contains(digest.substring(0, 12)),
                "report must carry the hash prefix, was: " + result.stdout);
        assertTrue(result.stdout.contains("Leaking.java"),
                "report must carry the file path, was: " + result.stdout);
        assertFalse(result.stdout.contains(blockedToken),
                "report must never echo the plaintext blocked name");
    }

    @Test
    @DisplayName("a clean tree passes and reports zero matches")
    void cleanTreePasses() throws Exception {
        Path registry = writeRegistry(sha256Hex(fixtureToken()));
        Path cleanFile = tempDir.resolve("src/Clean.java");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry);

        assertEquals(0, result.exitCode, "clean tree must pass, was: " + result.stdout);
        assertTrue(result.stdout.contains("result: CLEAN"),
                "report must state CLEAN, was: " + result.stdout);
        assertTrue(result.stdout.contains("0 match") || result.stdout.contains("CLEAN"),
                "report must show zero matches");
    }

    @Test
    @DisplayName("JSON report exposes leaked=true and no plaintext on a seeded leak")
    void jsonReportIsBlind() throws Exception {
        String blockedToken = fixtureToken();
        Path registry = writeRegistry(sha256Hex(blockedToken));
        Path leakingFile = tempDir.resolve("docs/notes.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, "mention " + blockedToken + " here\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, registry, "--json");

        assertEquals(1, result.exitCode, "JSON mode must still gate on exit code");
        assertTrue(result.stdout.contains("\"leaked\": true"),
                "JSON report must flag the leak, was: " + result.stdout);
        assertFalse(result.stdout.contains(blockedToken),
                "JSON report must never echo the plaintext blocked name");
    }

    // ------------------------------------------------------------------
    // Integration: the guard as a hard blocking PR gate
    // ------------------------------------------------------------------

    @Test
    @DisplayName("integration: seeded leaking tree refuses the PR step with non-zero exit")
    void seededLeakingTreeRefusesPrStep() throws Exception {
        String blockedToken = fixtureToken();
        Path registry = writeRegistry(sha256Hex(blockedToken));

        Path seeded = tempDir.resolve("seeded-tree");
        Files.createDirectories(seeded.resolve("src/main/java"));
        Files.createDirectories(seeded.resolve("docs"));
        Files.writeString(
                seeded.resolve("src/main/java/Seeded.java"),
                "// injected: " + blockedToken + "\nclass Seeded {}\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                seeded.resolve("docs/readme.md"),
                "# clean file\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(seeded, registry);

        assertNotEquals(0, result.exitCode,
                "the PR gate must be refused when a blocked token is present");
        assertEquals(1, result.exitCode, "leak exit code must be exactly 1");
        assertTrue(result.stdout.contains("Seeded.java"),
                "report must name the leaking file, was: " + result.stdout);
        assertFalse(result.stdout.contains("readme.md"),
                "report must not name clean files, was: " + result.stdout);
    }

    @Test
    @DisplayName("integration: end-to-end run on a clean copy of the repository passes")
    void cleanRepositoryCopyPasses() throws Exception {
        Path registry = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        Assumptions.assumeTrue(Files.isRegularFile(registry),
                "blocked-hash registry not present in this checkout");

        Path cleanCopy = tempDir.resolve("clean-copy");
        copyTree(repoRoot.resolve("scripts"), cleanCopy.resolve("scripts"));
        copyTree(repoRoot.resolve("docs/factory-2.0"), cleanCopy.resolve("docs/factory-2.0"));

        GuardResult result = runGuard(cleanCopy, cleanCopy.resolve("docs/factory-2.0/blocked_hashes.json"));

        assertEquals(0, result.exitCode,
                "clean repository copy must pass the gate, was: " + result.stdout + result.stderr);
        assertTrue(result.stdout.contains("result: CLEAN"),
                "report must state CLEAN, was: " + result.stdout);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    /**
     * Builds a fixture token at runtime so no plaintext blocked name is ever
     * committed to the repository. Deterministic by construction.
     */
    private static String fixtureToken() {
        return "blocked" + "Fixture" + "Token" + "Alpha";
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private GuardResult runGuard(Path root, Path registry, String... extraArgs) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(pythonExecutable());
        command.add(guardScript.toAbsolutePath().toString());
        command.add("--root");
        command.add(root.toAbsolutePath().toString());
        command.add("--registry");
        command.add(registry.toAbsolutePath().toString());
        for (String extra : extraArgs) {
            command.add(extra);
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String pythonExecutable() {
        String configured = System.getenv("PYTHON");
        return configured == null || configured.isBlank() ? "python3" : configured;
    }

    private static Path locateRepositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve(GUARD_RELATIVE))) {
                return current;
            }
            current = current.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static void copyTree(Path source, Path target) throws IOException {
        if (!Files.isDirectory(source)) {
            return;
        }
        try (var stream = Files.walk(source)) {
            for (Path path : (Iterable<Path>) stream::iterator) {
                Path relative = source.relativize(path);
                Path destination = target.resolve(relative);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.createDirectories(destination.getParent());
                    Files.copy(path, destination);
                }
            }
        }
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
