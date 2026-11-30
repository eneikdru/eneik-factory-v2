package com.eneik.factory.verification;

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

class LocalVerificationRunnerTest {

    private static final String BLOCKED_HASH = "deadbeefcafebabe0123456789abcdef";

    @TempDir
    Path root;

    private void write(String relative, String content) throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    @Test
    void cleanTreePasses() throws IOException {
        write("src/clean.txt", "nothing to see here");
        LocalVerificationRunner runner =
                new LocalVerificationRunner(root, List.of(BLOCKED_HASH));
        LocalVerificationRunner.VerificationResult result = runner.run();
        assertTrue(result.passed());
        assertEquals(0, result.exitCode());
    }

    @Test
    void injectedBlockedTokenFailsWithHashAndPathOnly() throws IOException {
        write("src/leak.txt", "token=" + BLOCKED_HASH);
        LocalVerificationRunner runner =
                new LocalVerificationRunner(root, List.of(BLOCKED_HASH));
        LocalVerificationRunner.VerificationResult result = runner.run();
        assertFalse(result.passed());
        assertEquals(1, result.exitCode());
        assertEquals(1, result.findings().size());
        LocalVerificationRunner.LeakFinding finding = result.findings().get(0);
        assertEquals(BLOCKED_HASH, finding.hash());
        assertTrue(finding.path().endsWith("leak.txt"));
    }

    @Test
    void skippedDirectoriesAreNotScanned() throws IOException {
        write("node_modules/vendor.txt", "token=" + BLOCKED_HASH);
        LocalVerificationRunner runner =
                new LocalVerificationRunner(root, List.of(BLOCKED_HASH));
        assertTrue(runner.run().passed());
    }
}
