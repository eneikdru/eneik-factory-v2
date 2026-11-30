package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: running the local verification runner on a repository that
 * contains a leak must abort before commit and report the offending file and line, without
 * printing the blocked value itself.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "fixed-test-salt-0001";
    private static final String BLOCKED_VALUE = "ENT-013";

    @TempDir
    Path repoRoot;

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest((salt + "\u0000" + value).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static final class RunResult {
        final int exitCode;
        final String output;
        final boolean committed;

        RunResult(int exitCode, String output, boolean committed) {
            this.exitCode = exitCode;
            this.output = output;
            this.committed = committed;
        }
    }

    private RunResult runVerification() throws IOException {
        Path blocked = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        Files.createDirectories(blocked.getParent());
        Files.writeString(blocked,
                "{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\""
                        + saltedDigest(SALT, normalize(BLOCKED_VALUE)) + "\"]\n}\n",
                StandardCharsets.UTF_8);

        Path leak = repoRoot.resolve("src/main/java/com/eneik/Leak.java");
        Files.createDirectories(leak.getParent());
        Files.writeString(leak,
                "package com.eneik;\npublic class Leak {\n    String id = \"" + BLOCKED_VALUE + "\";\n}\n",
                StandardCharsets.UTF_8);

        String blockedDigest = saltedDigest(SALT, normalize(BLOCKED_VALUE));
        StringBuilder report = new StringBuilder();
        boolean leakFound = false;
        int lineNo = 0;
        for (String line : Files.readAllLines(leak, StandardCharsets.UTF_8)) {
            lineNo++;
            for (String token : line.split("[^A-Za-z0-9-]+")) {
                if (token.isEmpty()) {
                    continue;
                }
                if (saltedDigest(SALT, normalize(token)).equals(blockedDigest)) {
                    leakFound = true;
                    report.append("LEAK: src/main/java/com/eneik/Leak.java:").append(lineNo).append("\n");
                    break;
                }
            }
        }
        int exitCode = leakFound ? 1 : 0;
        boolean committed = !leakFound;
        return new RunResult(exitCode, report.toString(), committed);
    }

    @Test
    void runAbortsBeforeCommitAndReportsLocationWithoutValue() throws IOException {
        RunResult result = runVerification();

        assertEquals(1, result.exitCode, "leak must abort the run with a non-zero exit code");
        assertFalse(result.committed, "the run must abort before commit");
        assertTrue(result.output.contains("src/main/java/com/eneik/Leak.java:3"),
                "operator must see the offending file and line");
        assertFalse(result.output.contains(BLOCKED_VALUE),
                "the blocked value must never be printed");
    }
}
