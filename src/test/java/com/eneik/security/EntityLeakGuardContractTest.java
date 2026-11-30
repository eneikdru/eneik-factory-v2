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
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Contract tests for the blind SHA-256 leak guard.
 *
 * <p>The guard is exercised as a subprocess so the assertions cover exactly what
 * CI sees: exit code and stdout. The tests never assert on a plaintext blocked
 * name in the guard's output, because the guard must not emit one.
 */
class EntityLeakGuardContractTest {

    private static final String INJECTED_TOKEN = "ZetaBlockedEntityName";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenExitsNonZeroAndReportsOnlyPathLineAndHashPrefix()
            throws Exception {
        Path hashes = writeBlockedHashes(List.of(sha256Hex(INJECTED_TOKEN)));
        Path surface = Files.createDirectories(tempDir.resolve("src"));
        Path artefact = surface.resolve("Leaky.java");
        Files.writeString(
                artefact,
                "class Leaky {\n    String name = \"" + INJECTED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashes, tempDir);

        assertEquals(1, result.exitCode(), "guard must exit non-zero on a match");
        String expectedPrefix = sha256Hex(INJECTED_TOKEN).substring(0, 12);
        assertTrue(
                result.stdout().contains("sha256:" + expectedPrefix),
                "report must contain the hash prefix of the match");
        assertTrue(
                result.stdout().contains("Leaky.java:2"),
                "report must contain the file path and line number of the match");
        assertFalse(
                result.stdout().contains(INJECTED_TOKEN),
                "guard output must never contain the plaintext blocked name");
        assertFalse(
                result.stderr().contains(INJECTED_TOKEN),
                "guard stderr must never contain the plaintext blocked name");
    }

    @Test
    void cleanTreeExitsZeroAndReportsCounts() throws Exception {
        Path hashes = writeBlockedHashes(List.of(sha256Hex(INJECTED_TOKEN)));
        Path surface = Files.createDirectories(tempDir.resolve("src"));
        Files.writeString(
                surface.resolve("Clean.java"),
                "class Clean {\n    String name = \"OrdinaryEntity\";\n}\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(hashes, tempDir);

        assertEquals(0, result.exitCode(), "guard must exit zero on a clean tree");
        assertTrue(
                result.stdout().contains("files_scanned=1"),
                "clean report must state how many files were scanned");
        assertTrue(
                result.stdout().matches("(?s).*hashes_compared=[1-9][0-9]*.*"),
                "clean report must state how many hashes were compared");
        assertTrue(result.stdout().contains("matches=0"), "clean report must report zero matches");
    }

    @Test
    void guardSourceContainsNoPlaintextBlockedName() throws Exception {
        Path guard = Path.of("scripts", "entity_leak_guard.py");
        assertTrue(Files.isRegularFile(guard), "guard script must exist at " + guard);
        String source = Files.readString(guard, StandardCharsets.UTF_8);
        assertFalse(
                source.contains(INJECTED_TOKEN),
                "guard source must not embed a plaintext blocked name");
        assertNotEquals(
                -1,
                source.indexOf("sha256"),
                "guard source must use SHA-256 digests as its comparison primitive");
    }

    private Path writeBlockedHashes(List<String> hashes) throws IOException {
        StringBuilder json = new StringBuilder("{\"hashes\":[");
        for (int i = 0; i < hashes.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append('"').append(hashes.get(i)).append('"');
        }
        json.append("]}");
        Path file = tempDir.resolve("blocked_hashes.json");
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private ProcessResult runGuard(Path hashes, Path root) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                "scripts/entity_leak_guard.py",
                "--hashes",
                hashes.toAbsolutePath().toString(),
                "--root",
                root.toAbsolutePath().toString(),
                "--surface",
                "src");
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard process must finish within 60 seconds");
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
