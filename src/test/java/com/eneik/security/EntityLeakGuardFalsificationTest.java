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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>Popper D008: a guard that is only ever observed passing on a clean tree is not
 * evidence that it can fail. These tests deliberately seed a leaking tree and assert
 * that the guard refuses it with a non-zero exit code and a report that names only the
 * hash and the file path.
 *
 * <p>No plaintext blocked name is committed to the repository. Fixture tokens are
 * derived at test time from a fixed seed string, so the outcome is reproducible and
 * the repository never contains the plaintext the guard is meant to catch.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_SEED = "eneik-falsification-fixture-token";

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("scripts/entity_leak_guard.py"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("could not locate repository root containing scripts/entity_leak_guard.py");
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

    private static ProcessResult runGuard(Path workingDirectory, Path hashesFile, Path scanRoot) throws Exception {
        Path guard = repositoryRoot().resolve("scripts/entity_leak_guard.py");
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guard.toString());
        command.add("--hashes");
        command.add(hashesFile.toString());
        command.add("--root");
        command.add(scanRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDirectory.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private static void writeHashes(Path hashesFile, String... digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\":[");
        for (int i = 0; i < digests.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append('"').append(digests[i]).append('"');
        }
        json.append("]}");
        Files.writeString(hashesFile, json.toString(), StandardCharsets.UTF_8);
    }

    @Test
    void injectedBlockedTokenMakesTheGuardFailWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        String plaintext = FIXTURE_SEED;
        String digest = sha256Hex(plaintext);

        Path hashesFile = tempDir.resolve("blocked_hashes.json");
        writeHashes(hashesFile, digest);

        Path scanRoot = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = scanRoot.resolve("leaking.txt");
        Files.writeString(leakingFile, "harmless prefix " + plaintext + " harmless suffix\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, hashesFile, scanRoot);

        assertNotEquals(0, result.exitCode(), "guard must refuse a tree containing a blocked token");
        assertTrue(result.output().contains(digest), "report must name the offending hash");
        assertTrue(result.output().contains("leaking.txt"), "report must name the offending file path");
        assertFalse(result.output().contains(plaintext), "report must never echo the plaintext token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path hashesFile = tempDir.resolve("blocked_hashes.json");
        writeHashes(hashesFile, sha256Hex(FIXTURE_SEED));

        Path scanRoot = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(scanRoot.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, hashesFile, scanRoot);

        assertEquals(0, result.exitCode(), "guard must pass a clean tree");
        assertFalse(result.output().contains(sha256Hex(FIXTURE_SEED)),
                "clean run must not report the blocked hash as a match");
    }

    @Test
    void guardRejectsAPlaintextEntryInTheHashRegistry(@TempDir Path tempDir) throws Exception {
        Path hashesFile = tempDir.resolve("blocked_hashes.json");
        writeHashes(hashesFile, FIXTURE_SEED);

        Path scanRoot = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(scanRoot.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tempDir, hashesFile, scanRoot);

        assertNotEquals(0, result.exitCode(), "a non-digest registry entry must be rejected, not silently ignored");
    }

    @Test
    void committedBlockedHashRegistryContainsOnlyDigests() throws Exception {
        Path registry = repositoryRoot().resolve("docs/factory-2.0/blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "blocked_hashes.json must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("\"") && trimmed.endsWith("\",") || trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                String candidate = trimmed.replaceAll("[\",]", "");
                if (candidate.isEmpty() || candidate.startsWith("_comment")) {
                    continue;
                }
                assertTrue(candidate.matches("[0-9a-f]{64}"),
                        "registry entries must be 64-char lowercase hex digests, found: " + candidate);
            }
        }
    }

    @Test
    void repositoryTreeScansEightySixEntitiesWithZeroMatches() throws Exception {
        Path root = repositoryRoot();
        Path hashesFile = root.resolve("docs/factory-2.0/blocked_hashes.json");
        ProcessResult result = runGuard(root, hashesFile, root.resolve("src/main/resources/ontology"));
        assertEquals(0, result.exitCode(), "clean repository ontology tree must pass the guard");
        assertTrue(result.output().contains("86"),
                "guard report must state that 86 entities were scanned, output was: " + result.output());
    }

    private record ProcessResult(int exitCode, String output) {}
}
