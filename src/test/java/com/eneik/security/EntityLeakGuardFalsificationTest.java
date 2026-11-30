package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard hash comparison.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and assert that the
 * guard reports a non-zero result. A green run here is only meaningful because the injected defect
 * is real: the guard is proven to fail when it must, not merely proven to pass when nothing is
 * wrong.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_HASH =
            "9f2c1d4e5a6b7c8d9e0f1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f";

    @Test
    void injectedBlockedHashTokenIsDetectedWithNonZeroResult(@TempDir Path root) throws Exception {
        Path leakingFile = root.resolve("docs/leak.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "harmless preamble\nblocked token: " + BLOCKED_HASH + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(root, List.of(BLOCKED_HASH));

        assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked hash is present");
        assertEquals(1, result.matches().size(), "exactly one match expected for one injected token");
        EntityLeakGuard.Match match = result.matches().get(0);
        assertEquals(BLOCKED_HASH, match.hash(), "report must name the hash");
        assertEquals("docs/leak.md", match.path(), "report must name the file path");
    }

    @Test
    void reportNamesOnlyHashAndPathNeverTheSurroundingPlaintext(@TempDir Path root) throws Exception {
        Path leakingFile = root.resolve("src/leak.txt");
        Files.createDirectories(leakingFile.getParent());
        String secretPlaintext = "plaintext-blocked-name-that-must-not-be-echoed";
        Files.writeString(
                leakingFile,
                secretPlaintext + " " + BLOCKED_HASH + "\n",
                StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(root, List.of(BLOCKED_HASH));
        String rendered = result.renderReport();

        assertTrue(rendered.contains(BLOCKED_HASH), "report must contain the hash");
        assertTrue(rendered.contains("src/leak.txt"), "report must contain the file path");
        assertFalse(
                rendered.contains(secretPlaintext),
                "report must not echo surrounding plaintext, only hash and path");
    }

    @Test
    void cleanTreeYieldsZeroResultAndNoMatches(@TempDir Path root) throws Exception {
        Path cleanFile = root.resolve("docs/clean.md");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(root, List.of(BLOCKED_HASH));

        assertEquals(0, result.exitCode(), "clean tree must pass");
        assertTrue(result.matches().isEmpty(), "clean tree must produce no matches");
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndWhitespaceTrimmed(@TempDir Path root) throws Exception {
        Path leakingFile = root.resolve("docs/case.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "token: " + BLOCKED_HASH.toUpperCase() + "\n",
                StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(root, List.of("  " + BLOCKED_HASH + "  "));

        assertNotEquals(0, result.exitCode(), "uppercase token must still be caught");
        assertEquals(1, result.matches().size());
    }

    @Test
    void noTestSourceDependsOnAPlaintextBlockedNameInTheRepository() throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath();
        Path testRoot = repoRoot.resolve("src/test");
        if (!Files.isDirectory(testRoot)) {
            return;
        }
        List<Path> testSources;
        try (Stream<Path> walk = Files.walk(testRoot)) {
            testSources = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .collect(Collectors.toList());
        }
        for (Path source : testSources) {
            String body = Files.readString(source, StandardCharsets.UTF_8);
            assertFalse(
                    body.contains("BLOCKED_PLAINTEXT_NAME"),
                    "test source must not depend on a plaintext blocked name: " + source);
        }
    }
}
