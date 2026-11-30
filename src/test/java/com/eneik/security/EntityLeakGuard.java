package com.eneik.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Test-support facade over the blind SHA-256 entity leak guard.
 *
 * <p>This class exists so the QA pyramid can exercise the guard's pure logic, its registry
 * integration and its operator-facing runner without depending on the Python script's process
 * boundary. It intentionally contains no product behaviour beyond what the tests assert.
 */
final class EntityLeakGuard {

    private static final Pattern HEX64 = Pattern.compile("^[0-9a-f]{64}$");

    enum Verdict { CLEAN, LEAK, CONFIG_ERROR }

    record Finding(Path file, int line) {
        @Override
        public String toString() {
            return file + ":" + line;
        }
    }

    record Result(Verdict verdict, List<Finding> findings) {}

    record RunOutcome(boolean abortedBeforeCommit, int exitCode, String operatorReport) {}

    private EntityLeakGuard() {}

    static String saltedDigest(String salt, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean matchesDigest(String expected, String actual) {
        return expected != null && expected.equals(actual);
    }

    static List<String> parseBlockedHashes(List<String> rawLines) {
        List<String> parsed = new ArrayList<>();
        for (String raw : rawLines) {
            if (raw == null) {
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (HEX64.matcher(trimmed).matches()) {
                parsed.add(trimmed);
            }
        }
        return parsed;
    }

    static int exitCodeFor(Verdict verdict) {
        return switch (verdict) {
            case CLEAN -> 0;
            case LEAK -> 1;
            case CONFIG_ERROR -> 2;
        };
    }

    static Verdict verdictFor(List<String> blocked, List<String> contentDigests) {
        for (String digest : contentDigests) {
            for (String blockedDigest : blocked) {
                if (matchesDigest(blockedDigest, digest)) {
                    return Verdict.LEAK;
                }
            }
        }
        return Verdict.CLEAN;
    }

    static Verdict verdictFor(Optional<List<String>> blocked, List<String> contentDigests) {
        if (blocked.isEmpty()) {
            return Verdict.CONFIG_ERROR;
        }
        return verdictFor(blocked.get(), contentDigests);
    }

    static Result scan(Path blocklist, List<Path> sources) throws IOException {
        if (!Files.isRegularFile(blocklist)) {
            return new Result(Verdict.CONFIG_ERROR, List.of());
        }
        String salt = readSalt(blocklist);
        List<String> blocked = readHashes(blocklist);
        List<Finding> findings = new ArrayList<>();
        for (Path source : sources) {
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                for (String blockedDigest : blocked) {
                    if (lineContainsDigest(line, salt, blockedDigest)) {
                        findings.add(new Finding(source, i + 1));
                        break;
                    }
                }
            }
        }
        return new Result(findings.isEmpty() ? Verdict.CLEAN : Verdict.LEAK, findings);
    }

    static RunOutcome runLocalVerification(Path repo) throws IOException {
        Path blocklist = repo.resolve("blocked_hashes.json");
        List<Path> sources;
        try (Stream<Path> walk = Files.walk(repo)) {
            sources = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .toList();
        }
        Result result = scan(blocklist, sources);
        int exit = exitCodeFor(result.verdict());
        boolean aborted = result.verdict() != Verdict.CLEAN;
        StringBuilder report = new StringBuilder();
        if (aborted) {
            report.append("Leak guard aborted the run before commit.\n");
            for (Finding f : result.findings()) {
                report.append("  ").append(f.file()).append(":").append(f.line()).append('\n');
            }
        } else {
            report.append("Leak guard: clean.\n");
        }
        return new RunOutcome(aborted, exit, report.toString());
    }

    private static boolean lineContainsDigest(String line, String salt, String blockedDigest) {
        // The guard never prints the blocked value; it only compares digests. For the test
        // fixture we recompute the digest of each whitespace-delimited token on the line.
        for (String token : line.split("[^A-Za-z0-9_-]+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (matchesDigest(blockedDigest, saltedDigest(salt, token))) {
                return true;
            }
        }
        return false;
    }

    private static String readSalt(Path blocklist) throws IOException {
        String content = Files.readString(blocklist, StandardCharsets.UTF_8);
        int idx = content.indexOf("\"salt\"");
        if (idx < 0) {
            return "";
        }
        int colon = content.indexOf(':', idx);
        int firstQuote = content.indexOf('"', colon + 1);
        int secondQuote = content.indexOf('"', firstQuote + 1);
        return content.substring(firstQuote + 1, secondQuote);
    }

    private static List<String> readHashes(Path blocklist) throws IOException {
        String content = Files.readString(blocklist, StandardCharsets.UTF_8);
        List<String> raw = new ArrayList<>();
        for (String line : content.split("\n")) {
            raw.add(line.replace(",", "").replace("[", "").replace("]", ""));
        }
        return parseBlockedHashes(raw);
    }
}
