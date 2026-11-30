package com.eneik.factory.security;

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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Security verification for the blind SHA-256 leak guard.
 *
 * <p>These tests exercise the guard as a black box: they never assert on a
 * plaintext blocked name, only on exit codes, hash prefixes and file
 * references. The blocked token used here is a synthetic fixture generated at
 * test time, so no real name is ever committed.
 */
class EntityLeakGuardTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "synthetic-blocked-entity-fixture";

    @Test
    void detectsInjectedBlockedTokenAndReportsOnlyPathLineAndHashPrefix(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path hashFile = writeHashFile(tempDir, SYNTHETIC_BLOCKED_TOKEN);
        Path surface = Files.createDirectories(tempDir.resolve("src"));
        Path artefact = surface.resolve("Leaky.java");
        Files.writeString(
                artefact,
                "class Leaky {\n    String name = \"" + SYNTHETIC_BLOCKED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, hashFile);

        assertEquals(1, result.exitCode, "guard must exit non-zero on a leak");
        assertTrue(result.stdout.contains("src/Leaky.java:2"), "report must name file and line");
        assertTrue(
                result.stdout.contains("sha256:" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN).substring(0, 12)),
                "report must include the hash prefix of the match");
        assertFalse(
                result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard stdout must never contain a plaintext blocked name");
        assertFalse(
                result.stderr.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard stderr must never contain a plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path hashFile = writeHashFile(tempDir, SYNTHETIC_BLOCKED_TOKEN);
        Path surface = Files.createDirectories(tempDir.resolve("src"));
        Files.writeString(
                surface.resolve("Clean.java"),
                "class Clean {\n    int value = 42;\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, hashFile);

        assertEquals(0, result.exitCode, "guard must exit zero on a clean tree");
        assertTrue(result.stdout.contains("CLEAN"), "clean report must state the outcome");
        assertTrue(result.stdout.contains("1 file(s) scanned"), "clean report must state files scanned");
        assertTrue(result.stdout.contains("1 hash(es) compared"), "clean report must state hashes compared");
    }

    @Test
    void singleImplementationCoversCodePromptsLogsAndContextBundles(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path hashFile = writeHashFile(tempDir, SYNTHETIC_BLOCKED_TOKEN);
        List<String> surfaces = List.of("src", "prompts", "logs", "context-bundles");
        for (String surface : surfaces) {
            Path dir = Files.createDirectories(tempDir.resolve(surface));
            Files.writeString(
                    dir.resolve("artefact.txt"),
                    "prefix " + SYNTHETIC_BLOCKED_TOKEN + " suffix\n",
                    StandardCharsets.UTF_8);
        }

        GuardResult result = runGuard(tempDir, hashFile);

        assertEquals(1, result.exitCode, "guard must detect the token on every surface");
        for (String surface : surfaces) {
            assertTrue(
                    result.stdout.contains(surface + "/artefact.txt:1"),
                    "single scanner must cover the " + surface + " surface");
        }
        assertFalse(result.stdout.contains(SYNTHETIC_BLOCKED_TOKEN));
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws IOException {
        Path guardSource = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.isRegularFile(guardSource), "guard source must exist");
        String source = Files.readString(guardSource, StandardCharsets.UTF_8);
        assertFalse(
                source.contains(SYNTHETIC_BLOCKED_TOKEN),
                "guard source must not embed a plaintext blocked name");
        assertNotEquals(
                -1,
                source.indexOf("sha256"),
                "guard source must operate on SHA-256 digests");
    }

    private static Path writeHashFile(Path root, String blockedToken)
            throws IOException, NoSuchAlgorithmException {
        Path hashDir = Files.createDirectories(root.resolve("docs").resolve("factory-2.0"));
        Path hashFile = hashDir.resolve("blocked_hashes.json");
        Files.writeString(
                hashFile,
                "[\"" + sha256Hex(blockedToken) + "\"]\n",
                StandardCharsets.UTF_8);
        return hashFile;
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

    private static GuardResult runGuard(Path root, Path hashFile)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                "scripts/entity_leak_guard.py",
                "--root",
                root.toAbsolutePath().toString(),
                "--hash-file",
                hashFile.toAbsolutePath().toString());
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {}
}
