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
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey: the local verification
 * runner is executed on a repository that contains a leak.
 *
 * <p>The run must abort before commit, and the operator must see the offending
 * file and line without the blocked value being printed.
 *
 * <p>This test drives the real guard script over a real repository-shaped
 * directory. It asserts on the real exit code and the real captured output,
 * so a PASS here is true only when the condition actually held (Tarski
 * T-schema), not when a mock claimed it did.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";
    private static final String LEAK_TOKEN = "EndToEndLeakTokenQaFixture";
    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    @DisplayName("the run aborts before commit and names the offending file and line")
    void runAbortsBeforeCommitAndNamesFileAndLine(@TempDir Path repo) throws Exception {
        Path sourceDir = repo.resolve("src/main/java/com/eneik/factory/registry");
        Files.createDirectories(sourceDir);
        Path leakingFile = sourceDir.resolve("Leaking.java");
        Files.writeString(leakingFile,
                "package com.eneik.factory.registry;\n"
                        + "\n"
                        + "class Leaking {\n"
                        + "    String token = \"" + LEAK_TOKEN + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = writeBlockedHashes(repo, List.of(sha256Hex(FIXED_SALT + LEAK_TOKEN)));

        GuardResult result = runGuard(repo, blockedHashes);

        assertNotEquals(0, result.exitCode(),
                "the run must abort before commit when a leak is present: " + result.output());
        assertTrue(result.output().contains("Leaking.java"),
                "the operator must see the offending file: " + result.output());
        assertTrue(result.output().contains(":4") || result.output().contains("line 4"),
                "the operator must see the offending line number: " + result.output());
        assertFalse(result.output().contains(LEAK_TOKEN),
                "the operator must NOT see the blocked value itself: " + result.output());
    }

    @Test
    @DisplayName("a clean repository lets the run proceed")
    void cleanRepositoryLetsRunProceed(@TempDir Path repo) throws Exception {
        Path sourceDir = repo.resolve("src/main/java/com/eneik/factory/registry");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("Clean.java"),
                "package com.eneik.factory.registry;\n\nclass Clean {}\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = writeBlockedHashes(repo, List.of(sha256Hex(FIXED_SALT + LEAK_TOKEN)));

        GuardResult result = runGuard(repo, blockedHashes);

        assertEquals(0, result.exitCode(),
                "a clean repository must let the run proceed: " + result.output());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static Path writeBlockedHashes(Path dir, List<String> digests) throws IOException {
        Path blockedHashes = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"hashes\": [\n");
        json.append(String.join(",\n", digests.stream().map(d -> "    \"" + d + "\"").toList()));
        json.append("\n  ]\n}\n");
        Files.writeString(blockedHashes, json.toString(), StandardCharsets.UTF_8);
        return blockedHashes;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static GuardResult runGuard(Path repo, Path blockedHashes) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blockedHashes.toAbsolutePath().toString(),
                "--salt", FIXED_SALT,
                "--path", repo.toAbsolutePath().toString());
        builder.directory(repo.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    private record GuardResult(int exitCode, String output) {
    }
}
