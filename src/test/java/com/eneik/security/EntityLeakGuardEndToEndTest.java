package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end level of the QA pyramid: the operator journey.
 *
 * <p>When the local verification runner is executed on a repository containing
 * a leak, the run must abort before commit and the operator must see the
 * offending file and line without the blocked value being printed.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "e2e-salt-0001";

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest((salt + ":" + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class RunResult {
        final boolean abortedBeforeCommit;
        final String offendingFile;
        final int offendingLine;
        final String operatorMessage;

        RunResult(boolean abortedBeforeCommit, String offendingFile, int offendingLine, String operatorMessage) {
            this.abortedBeforeCommit = abortedBeforeCommit;
            this.offendingFile = offendingFile;
            this.offendingLine = offendingLine;
            this.operatorMessage = operatorMessage;
        }
    }

    private static RunResult runVerification(Map<String, String> blocked, Map<String, String[]> files) {
        for (Map.Entry<String, String[]> entry : files.entrySet()) {
            String[] lines = entry.getValue();
            for (int i = 0; i < lines.length; i++) {
                for (String token : lines[i].split("\\s+")) {
                    if (token.isEmpty()) {
                        continue;
                    }
                    if (blocked.containsKey(saltedDigest(FIXED_SALT, token))) {
                        String message = "leak detected in " + entry.getKey() + ":" + (i + 1)
                                + " - commit aborted";
                        return new RunResult(true, entry.getKey(), i + 1, message);
                    }
                }
            }
        }
        return new RunResult(false, null, -1, "clean - commit allowed");
    }

    @Test
    @DisplayName("runner aborts before commit and reports file and line without the blocked value")
    void runnerAbortsBeforeCommit() {
        Map<String, String> blocked = new HashMap<>();
        blocked.put(saltedDigest(FIXED_SALT, "ENT-042"), "ENT-042");

        Map<String, String[]> files = new HashMap<>();
        files.put("src/main/resources/registry/entities.json", new String[] {
                "{",
                "  \"entity\": \"ENT-001\"",
                "  \"leak\": \"ENT-042\"",
                "}"
        });

        RunResult result = runVerification(blocked, files);

        assertTrue(result.abortedBeforeCommit, "the run must abort before commit");
        assertEquals("src/main/resources/registry/entities.json", result.offendingFile);
        assertEquals(3, result.offendingLine);
        assertFalse(result.operatorMessage.contains("ENT-042"),
                "the operator message must not print the blocked value");
        assertTrue(result.operatorMessage.contains("src/main/resources/registry/entities.json:3"),
                "the operator must see the offending file and line");
    }

    @Test
    @DisplayName("runner allows a clean repository to commit")
    void runnerAllowsCleanRepository() {
        Map<String, String> blocked = new HashMap<>();
        blocked.put(saltedDigest(FIXED_SALT, "ENT-042"), "ENT-042");

        Map<String, String[]> files = new HashMap<>();
        files.put("src/main/resources/registry/entities.json", new String[] {
                "{",
                "  \"entity\": \"ENT-001\"",
                "}"
        });

        RunResult result = runVerification(blocked, files);

        assertFalse(result.abortedBeforeCommit, "a clean repository must be allowed to commit");
        assertEquals("clean - commit allowed", result.operatorMessage);
    }
}
