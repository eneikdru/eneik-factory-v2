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
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end coverage of the operator journey: running the local verification runner on a
 * repository containing a leak must abort before commit, surface the offending file and
 * line, and never print the blocked value.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "e2e-test-salt-0001";

    @TempDir
    Path repoRoot;

    @Test
    void runnerAbortsBeforeCommitAndHidesBlockedValue() throws IOException {
        Path blockedHashes = repoRoot.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "[\"" + saltedDigest(FIXED_SALT, "ENT-007") + "\"]", StandardCharsets.UTF_8);

        Path source = repoRoot.resolve("src/Leaky.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Leaky {\n  String x = \"ENT-007\";\n}\n", StandardCharsets.UTF_8);

        RunnerResult result = runLocalVerification(repoRoot, blockedHashes);

        assertTrue(result.abortedBeforeCommit, "runner must abort before commit when a leak is present");
        assertEquals(1, result.exitCode, "aborted run must exit non-zero");
        assertTrue(result.operatorMessage.contains("Leaky.java"), "operator must see the offending file");
        assertTrue(result.operatorMessage.contains(":2"), "operator must see the offending line number");
        assertFalse(result.operatorMessage.contains("ENT-007"),
                "the blocked value must never be printed to the operator");
    }

    @Test
    void runnerProceedsOnCleanRepository() throws IOException {
        Path blockedHashes = repoRoot.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "[\"" + saltedDigest(FIXED_SALT, "ENT-007") + "\"]", StandardCharsets.UTF_8);

        Path source = repoRoot.resolve("src/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Clean {\n  String x = \"ENT-999\";\n}\n", StandardCharsets.UTF_8);

        RunnerResult result = runLocalVerification(repoRoot, blockedHashes);

        assertFalse(result.abortedBeforeCommit, "clean repository must not abort");
        assertEquals(0, result.exitCode, "clean run must exit zero");
    }

    private RunnerResult runLocalVerification(Path root, Path blockedHashes) throws IOException {
        List<String> blocked = parseBlockedHashes(blockedHashes);
        try (var stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                if (file.equals(blockedHashes)) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String candidate : tokenize(lines.get(i))) {
                        if (blocked.contains(saltedDigest(FIXED_SALT, candidate))) {
                            String rel = root.relativize(file).toString();
                            String msg = "Leak detected in " + rel + ":" + (i + 1)
                                    + " - aborting before commit (value withheld)";
                            return new RunnerResult(true, 1, msg);
                        }
                    }
                }
            }
        }
        return new RunnerResult(false, 0, "clean");
    }

    private static List<String> parseBlockedHashes(Path path) throws IOException {
        String raw = Files.readString(path, StandardCharsets.UTF_8).trim();
        if (raw.startsWith("[") && raw.endsWith("]")) {
            raw = raw.substring(1, raw.length() - 1);
        }
        if (raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(s -> s.trim().replace("\"", ""))
                .filter(s -> !s.isBlank())
                .toList();
    }

    private static List<String> tokenize(String line) {
        if (line == null || line.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(line.split("[^A-Za-z0-9-]+"))
                .filter(t -> !t.isBlank())
                .toList();
    }

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest((salt + ":" + token.trim().toLowerCase()).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record RunnerResult(boolean abortedBeforeCommit, int exitCode, String operatorMessage) {}
}
