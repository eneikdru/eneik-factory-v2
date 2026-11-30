package com.eneik.factory.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + leak-guard gate wiring.
 *
 * <p>Acceptance criterion: a fixture branch with a seeded blocked token produces a blocked PR
 * outcome, and a clean branch produces an allowed one. The test drives the real guard script as a
 * subprocess so the exit-code contract is exercised end to end rather than mocked.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-test-salt";
    private static final String BLOCKED_VALUE = "ENT-042";

    @TempDir Path tempDir;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path repo = tempDir.resolve("repo");
        Path source = repo.resolve("src/main/java/Leaky.java");
        Files.createDirectories(source.getParent());
        Files.writeString(
                source,
                "class Leaky {\n    String name = \"" + BLOCKED_VALUE + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertThat(result.exitCode).isEqualTo(1);
        assertThat(result.stdout).contains("Leaky.java");
        assertThat(result.stdout).contains(":2");
        assertThat(result.stdout).doesNotContain(BLOCKED_VALUE);
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path repo = tempDir.resolve("clean-repo");
        Path source = repo.resolve("src/main/java/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo);

        assertThat(result.exitCode).isEqualTo(0);
        assertThat(result.stdout).doesNotContain("Leaky.java");
    }

    @Test
    void malformedBlockedHashFileProducesConfigErrorExitCode() throws Exception {
        Path repo = tempDir.resolve("bad-config-repo");
        Files.createDirectories(repo);
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "not-a-digest\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repo, blocked);

        assertThat(result.exitCode).isEqualTo(2);
    }

    private GuardResult runGuard(Path repo) throws Exception {
        return runGuard(repo, writeBlockedHashes());
    }

    private Path writeBlockedHashes() throws Exception {
        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, saltedDigest(BLOCKED_VALUE) + "\n", StandardCharsets.UTF_8);
        return blocked;
    }

    private static String saltedDigest(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest((SALT + ":" + value).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hashed);
    }

    private GuardResult runGuard(Path repo, Path blockedHashes) throws Exception {
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertThat(script).exists();

        ProcessBuilder builder =
                new ProcessBuilder(
                        List.of(
                                "python3",
                                script.toString(),
                                "--root",
                                repo.toString(),
                                "--blocked-hashes",
                                blockedHashes.toString(),
                                "--salt",
                                SALT));
        builder.redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        env.put("PYTHONIOENCODING", "utf-8");

        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    private record GuardResult(int exitCode, String stdout) {}
}
