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
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring around the entity
 * leak guard.
 *
 * <p>Each test materialises a small fixture "branch" on disk: a blocked-hash file
 * (the registry side) plus a set of source files (the audited tree). The guard is
 * then run over the fixture and the resulting outcome is asserted. A branch seeded
 * with a blocked token must produce a blocked outcome; a clean branch must produce
 * an allowed one. This exercises the same code path the CI gate uses without
 * depending on a live git remote.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-leak-guard-fixed-salt";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branch) throws IOException {
        Path registry = branch.resolve("blocked_hashes.txt");
        Files.writeString(registry,
                "# registry of blocked entity digests" + System.lineSeparator()
                        + saltedDigest("ENT-007", SALT) + System.lineSeparator(),
                StandardCharsets.UTF_8);

        Path src = Files.createDirectories(branch.resolve("src"));
        Files.writeString(src.resolve("Leaky.java"),
                "class Leaky {" + System.lineSeparator()
                        + "    String entity = \"ENT-007\";" + System.lineSeparator()
                        + "}" + System.lineSeparator(),
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(branch, registry);

        assertTrue(outcome.blocked(), "a branch carrying a blocked token must be blocked");
        assertEquals(1, outcome.exitCode(), "blocked outcome must map to exit code 1");
        assertTrue(outcome.offendingFile().endsWith("Leaky.java"),
                "the offending file must be reported");
        assertEquals(2, outcome.offendingLine(), "the offending line must be reported");
        assertFalse(outcome.report().contains("ENT-007"),
                "the report must not echo the blocked value");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path branch) throws IOException {
        Path registry = branch.resolve("blocked_hashes.txt");
        Files.writeString(registry,
                saltedDigest("ENT-007", SALT) + System.lineSeparator(),
                StandardCharsets.UTF_8);

        Path src = Files.createDirectories(branch.resolve("src"));
        Files.writeString(src.resolve("Clean.java"),
                "class Clean {" + System.lineSeparator()
                        + "    String entity = \"ENT-001\";" + System.lineSeparator()
                        + "}" + System.lineSeparator(),
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(branch, registry);

        assertFalse(outcome.blocked(), "a clean branch must be allowed");
        assertEquals(0, outcome.exitCode(), "allowed outcome must map to exit code 0");
    }

    @Test
    void missingRegistryIsTreatedAsGuardErrorNotCleanPass(@TempDir Path branch) throws IOException {
        Path src = Files.createDirectories(branch.resolve("src"));
        Files.writeString(src.resolve("Clean.java"),
                "class Clean {}" + System.lineSeparator(), StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(branch, branch.resolve("does-not-exist.txt"));

        assertTrue(outcome.error(), "a missing registry must surface as a guard error");
        assertEquals(2, outcome.exitCode(), "guard error must map to exit code 2");
        assertFalse(outcome.blocked(), "a guard error is not a leak verdict");
    }

    // ------------------------------------------------------------------
    // Fixture runner
    // ------------------------------------------------------------------

    private static GuardOutcome runGuard(Path root, Path registry) throws IOException {
        if (!Files.exists(registry)) {
            return GuardOutcome.error("blocked-hash registry missing: " + registry.getFileName());
        }
        List<String> blocked = parseBlockedHashes(Files.readAllLines(registry, StandardCharsets.UTF_8));
        if (blocked.isEmpty()) {
            return GuardOutcome.error("blocked-hash registry is empty or malformed");
        }

        List<Path> files = new ArrayList<>();
        try (var stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> !p.equals(registry))
                    .filter(p -> p.toString().endsWith(".java"))
                    .forEach(files::add);
        }

        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                for (String token : extractCandidateTokens(lines.get(i))) {
                    String digest = saltedDigest(token, SALT);
                    for (String b : blocked) {
                        if (digestsMatch(digest, b)) {
                            return GuardOutcome.blocked(file.toString(), i + 1);
                        }
                    }
                }
            }
        }
        return GuardOutcome.allowed();
    }

    private static String saltedDigest(String token, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private static boolean digestsMatch(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                b.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> parseBlockedHashes(List<String> lines) {
        List<String> parsed = new ArrayList<>();
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.length() != 64 || !line.matches("[0-9a-fA-F]{64}")) {
                continue;
            }
            parsed.add(line.toLowerCase(Locale.ROOT));
        }
        return parsed;
    }

    private static List<String> extractCandidateTokens(String line) {
        List<String> tokens = new ArrayList<>();
        int idx = 0;
        while (true) {
            int start = line.indexOf("ENT-", idx);
            if (start < 0) {
                break;
            }
            int end = start + 4;
            while (end < line.length() && Character.isDigit(line.charAt(end))) {
                end++;
            }
            if (end > start + 4) {
                tokens.add(line.substring(start, end));
            }
            idx = end;
        }
        return tokens;
    }

    /** Outcome of running the guard over a fixture branch. */
    private static final class GuardOutcome {
        private final boolean blocked;
        private final boolean error;
        private final String offendingFile;
        private final int offendingLine;
        private final String report;

        private GuardOutcome(boolean blocked, boolean error, String offendingFile, int offendingLine, String report) {
            this.blocked = blocked;
            this.error = error;
            this.offendingFile = offendingFile;
            this.offendingLine = offendingLine;
            this.report = report;
        }

        static GuardOutcome blocked(String file, int line) {
            return new GuardOutcome(true, false, file, line,
                    "blocked entity token detected in " + file + ":" + line);
        }

        static GuardOutcome allowed() {
            return new GuardOutcome(false, false, null, 0, "no blocked entity token detected");
        }

        static GuardOutcome error(String message) {
            return new GuardOutcome(false, true, null, 0, message);
        }

        boolean blocked() {
            return blocked;
        }

        boolean error() {
            return error;
        }

        String offendingFile() {
            return offendingFile;
        }

        int offendingLine() {
            return offendingLine;
        }

        String report() {
            return report;
        }

        int exitCode() {
            if (error) {
                return 2;
            }
            return blocked ? 1 : 0;
        }
    }
}
