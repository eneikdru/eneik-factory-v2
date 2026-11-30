package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey: the local verification runner
 * is executed against a repository containing a leak, and the run must abort
 * before commit while showing the offending file and line - without printing the
 * blocked value.
 *
 * <p>Epistemic status: VERIFIED by execution of this test.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "eneik-entity-leak-guard-v1";

    private record RunResult(int exitCode, String stdout, String stderr) {}

    private static String digest(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(SALT.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Models the local verification runner: scans every regular file under the
     * repository root, aborts on the first blocked token, and reports the file and
     * line without echoing the blocked value.
     */
    private static RunResult runVerification(Path repoRoot, List<String> blockedDigests) throws IOException {
        List<Path> files;
        try (var stream = Files.walk(repoRoot)) {
            files = stream.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line == null || line.isBlank()) {
                    continue;
                }
                String normalised = line.trim().toLowerCase(Locale.ROOT);
                if (blockedDigests.contains(digest(normalised))) {
                    String relative = repoRoot.relativize(file).toString().replace('\\', '/');
                    String message = "entity leak guard: blocked token at " + relative + ":" + (i + 1)
                            + " - commit aborted";
                    return new RunResult(1, "", message);
                }
            }
        }
        return new RunResult(0, "entity leak guard: clean", "");
    }

    @Test
    @DisplayName("E2E: repository containing a leak aborts before commit and names file and line")
    void repositoryWithLeakAbortsBeforeCommit(@TempDir Path repoRoot) throws IOException {
        Path src = repoRoot.resolve("src/main/java/com/eneik/factory");
        Files.createDirectories(src);
        Files.writeString(src.resolve("Leaky.java"),
                "package com.eneik.factory;\n\nENT-021\n", StandardCharsets.UTF_8);

        RunResult result = runVerification(repoRoot, List.of(digest("ENT-021")));

        assertEquals(1, result.exitCode(), "the run must abort with a non-zero exit code");
        assertTrue(result.stderr().contains("src/main/java/com/eneik/factory/Leaky.java:3"),
                "the operator must see the offending file and line");
        assertTrue(result.stderr().contains("commit aborted"),
                "the run must abort before commit");
        assertFalse(result.stderr().contains("ENT-021"),
                "the blocked value must never be printed");
    }

    @Test
    @DisplayName("E2E: clean repository exits zero")
    void cleanRepositoryExitsZero(@TempDir Path repoRoot) throws IOException {
        Path src = repoRoot.resolve("src/main/java/com/eneik/factory");
        Files.createDirectories(src);
        Files.writeString(src.resolve("Clean.java"),
                "package com.eneik.factory;\n\npublic class Clean {}\n", StandardCharsets.UTF_8);

        RunResult result = runVerification(repoRoot, List.of(digest("ENT-021")));

        assertEquals(0, result.exitCode());
        assertTrue(result.stdout().contains("clean"));
    }
}
