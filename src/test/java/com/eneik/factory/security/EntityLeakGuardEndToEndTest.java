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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end coverage of the operator journey for the leak guard.
 *
 * <p>Acceptance criterion: when the local verification runner is executed on a repository
 * containing a leak, the run aborts before commit and the operator sees the offending file and
 * line without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-test-salt";
    private static final String BLOCKED_VALUE = "ENT-042";

    @TempDir Path tempDir;

    @Test
    void verificationRunnerAbortsBeforeCommitOnLeak() throws Exception {
        Path repo = tempDir.resolve("repo");
        Path source = repo.resolve("src/main/java/Leaky.java");
        Files.createDirectories(source.getParent());
        Files.writeString(
                source,
                "class Leaky {\n    String name = \"" + BLOCKED_VALUE + "\";\n}\n",
                StandardCharsets.UTF_8);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, saltedDigest(BLOCKED_VALUE) + "\n", StandardCharsets.UTF_8);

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
                                blocked.toString(),
                                "--salt",
                                SALT));
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertThat(exitCode)
                .as("runner must abort (non-zero) so the commit step is skipped")
                .isNotEqualTo(0);
        assertThat(output).contains("Leaky.java");
        assertThat(output).contains(":2");
        assertThat(output)
                .as("the blocked value must never be echoed to the operator")
                .doesNotContain(BLOCKED_VALUE);
    }

    @Test
    void verificationRunnerAllowsCleanRepository() throws Exception {
        Path repo = tempDir.resolve("clean-repo");
        Path source = repo.resolve("src/main/java/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean {}\n", StandardCharsets.UTF_8);

        Path blocked = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blocked, saltedDigest(BLOCKED_VALUE) + "\n", StandardCharsets.UTF_8);

        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder builder =
                new ProcessBuilder(
                        List.of(
                                "python3",
                                script.toString(),
                                "--root",
                                repo.toString(),
                                "--blocked-hashes",
                                blocked.toString(),
                                "--salt",
                                SALT));
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertThat(exitCode).isEqualTo(0);
        assertThat(output).doesNotContain("Leaky.java");
    }

    private static String saltedDigest(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest((SALT + ":" + value).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hashed);
    }
}
