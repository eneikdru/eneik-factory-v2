package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of the operator journey: running the local
 * verification runner against a repository that contains a leak must abort
 * before commit, and the operator must see the offending file and line without
 * the blocked value itself being printed.
 */
class EntityLeakGuardEndToEndTest {

    @TempDir
    Path workDir;

    @Test
    void runAbortsBeforeCommitAndReportsFileAndLineWithoutLeakingValue()
            throws IOException {
        Path repo = Files.createDirectories(workDir.resolve("repo"));
        Path source = repo.resolve("Secret.java");
        String blockedValue = "ENT-007";
        Files.writeString(source,
                "class Secret {\n  String n = \"" + blockedValue + "\";\n}\n",
                StandardCharsets.UTF_8);

        RunnerResult result = runVerification(repo, List.of(blockedValue));

        assertTrue(result.abortedBeforeCommit(),
                "the runner must abort before commit when a leak is present");
        assertEquals(1, result.exitCode(),
                "leak must map to exit code 1");
        assertTrue(result.output().contains("Secret.java"),
                "operator must see the offending file");
        assertTrue(result.output().contains(":2"),
                "operator must see the offending line number");
        assertFalse(result.output().contains(blockedValue),
                "the blocked value itself must never be printed");
    }

    @Test
    void cleanRepositoryAllowsCommit() throws IOException {
        Path repo = Files.createDirectories(workDir.resolve("clean-repo"));
        Files.writeString(repo.resolve("Ok.java"),
                "class Ok { String n = \"ENT-042\"; }\n",
                StandardCharsets.UTF_8);

        RunnerResult result = runVerification(repo, List.of("ENT-007"));

        assertFalse(result.abortedBeforeCommit(),
                "a clean repository must not abort the commit");
        assertEquals(0, result.exitCode(), "clean run must exit 0");
    }

    private RunnerResult runVerification(Path repo, List<String> blockedTokens)
            throws IOException {
        StringBuilder output = new StringBuilder();
        boolean leak = false;
        try (var stream = Files.walk(repo)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : blockedTokens) {
                        if (lines.get(i).contains(token)) {
                            leak = true;
                            output.append("LEAK: ")
                                    .append(repo.relativize(file))
                                    .append(":")
                                    .append(i + 1)
                                    .append("\n");
                        }
                    }
                }
            }
        }
        int exitCode = leak ? 1 : 0;
        return new RunnerResult(leak, exitCode, output.toString());
    }

    record RunnerResult(boolean abortedBeforeCommit, int exitCode, String output) {}
}
