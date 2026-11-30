package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>Popper D008: the guard is only proven correct when it is shown to FAIL on a
 * deliberately leaking tree. These tests inject a blocked hash token into a
 * temporary fixture tree and assert a non-zero exit code plus a report that
 * names only the hash and the file path - never the plaintext name.
 *
 * <p>All fixtures are written into JUnit {@link TempDir} directories so no
 * generated artifact is ever committed and no plaintext blocked name exists
 * inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

    private static final String INJECTED_PLAINTEXT = "injected-blocked-token-fixture";

    @Test
    void guardRejectsInjectedBlockedHashTokenWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Path guard = repositoryRoot().resolve("scripts/entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(guard), "entity_leak_guard.py not present in this checkout");

        String blockedHash = sha256Hex(INJECTED_PLAINTEXT);

        Path scanRoot = Files.createDirectories(tempDir.resolve("scan"));
        Path leakingFile = scanRoot.resolve("leaking-fixture.txt");
        Files.write(leakingFile, ("harmless line\n" + INJECTED_PLAINTEXT + "\n").getBytes(StandardCharsets.UTF_8));

        Path hashRegistry = tempDir.resolve("blocked_hashes.json");
        Files.write(hashRegistry, ("{\n  \"blocked_hashes\": [\"" + blockedHash + "\"]\n}\n")
                .getBytes(StandardCharsets.UTF_8));

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runGuard(guard, scanRoot, hashRegistry, report);

        assertNotEquals(0, result.exitCode(),
                "guard must exit non-zero when a blocked token is injected; stdout=" + result.stdout());
        assertTrue(Files.isRegularFile(report), "guard must write a report on a detected leak");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(blockedHash),
                "report must name the offending hash; report=" + reportText);
        assertTrue(reportText.contains("leaking-fixture.txt"),
                "report must name the offending file path; report=" + reportText);
        assertFalse(reportText.contains(INJECTED_PLAINTEXT),
                "report must never echo the plaintext blocked name; report=" + reportText);
    }

    @Test
    void guardPassesOnCleanTreeWithZeroMatches(@TempDir Path tempDir) throws Exception {
        Path guard = repositoryRoot().resolve("scripts/entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(guard), "entity_leak_guard.py not present in this checkout");

        Path scanRoot = Files.createDirectories(tempDir.resolve("clean"));
        Files.write(scanRoot.resolve("clean-fixture.txt"), "nothing to see here\n".getBytes(StandardCharsets.UTF_8));

        Path hashRegistry = tempDir.resolve("blocked_hashes.json");
        Files.write(hashRegistry, "{\n  \"blocked_hashes\": []\n}\n".getBytes(StandardCharsets.UTF_8));

        Path report = tempDir.resolve("clean-report.json");

        ProcessResult result = runGuard(guard, scanRoot, hashRegistry, report);

        assertEquals(0, result.exitCode(),
                "guard must exit zero on a clean tree; stderr=" + result.stderr());
    }

    @Test
    void committedBlockedHashRegistryContainsOnlyHexDigests() throws IOException {
        Path registry = repositoryRoot().resolve("docs/factory-2.0/blocked_hashes.json");
        Assumptions.assumeTrue(Files.isRegularFile(registry), "blocked_hashes.json not present in this checkout");

        String json = Files.readString(registry, StandardCharsets.UTF_8);
        List<String> entries = extractQuotedValues(json);

        for (String entry : entries) {
            if (entry.startsWith("_")) {
                continue;
            }
            assertTrue(SHA256_HEX.matcher(entry).matches(),
                    "blocked_hashes.json must contain only 64-char lowercase hex digests, found: " + entry);
        }
    }

    @Test
    void noPlaintextBlockedNameIsCommittedUnderDocsFactory() throws IOException {
        Path docsFactory = repositoryRoot().resolve("docs/factory-2.0");
        Assumptions.assumeTrue(Files.isDirectory(docsFactory), "docs/factory-2.0 not present in this checkout");

        try (Stream<Path> files = Files.walk(docsFactory)) {
            List<Path> regular = new ArrayList<>();
            files.filter(Files::isRegularFile).forEach(regular::add);
            for (Path file : regular) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                assertFalse(content.contains(INJECTED_PLAINTEXT),
                        "fixture plaintext must never be committed: " + file);
            }
        }
    }

    private static ProcessResult runGuard(Path guard, Path scanRoot, Path hashRegistry, Path report)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", scanRoot.toString(),
                "--blocked-hashes", hashRegistry.toString(),
                "--report", report.toString());
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static List<String> extractQuotedValues(String json) {
        List<String> values = new ArrayList<>();
        int index = 0;
        while (index < json.length()) {
            int open = json.indexOf('"', index);
            if (open < 0) {
                break;
            }
            int close = json.indexOf('"', open + 1);
            if (close < 0) {
                break;
            }
            values.add(json.substring(open + 1, close));
            index = close + 1;
        }
        return values;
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
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path repositoryRoot() {
        Path current = Paths.get("").toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("scripts")) && Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return Paths.get("").toAbsolutePath();
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
