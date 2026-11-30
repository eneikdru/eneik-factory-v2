package com.eneik.factory.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs the local verification gate over a repository tree.
 *
 * <p>The runner delegates the actual leak scan to {@code scripts/entity_leak_guard.py}
 * and reports the number of entities scanned and the number of matches found.
 * A clean tree must yield {@code matches == 0} and {@code passed == true}.</p>
 */
public final class LocalVerificationRunner {

    private final Path repoRoot;
    private final Path guardScript;
    private final Path blockedHashes;
    private final Path scanRoot;

    public LocalVerificationRunner(Path repoRoot) {
        this(repoRoot,
                repoRoot.resolve("scripts/entity_leak_guard.py"),
                repoRoot.resolve("docs/factory-2.0/blocked_hashes.json"),
                repoRoot);
    }

    public LocalVerificationRunner(Path repoRoot, Path guardScript, Path blockedHashes, Path scanRoot) {
        this.repoRoot = Objects.requireNonNull(repoRoot, "repoRoot");
        this.guardScript = Objects.requireNonNull(guardScript, "guardScript");
        this.blockedHashes = Objects.requireNonNull(blockedHashes, "blockedHashes");
        this.scanRoot = Objects.requireNonNull(scanRoot, "scanRoot");
    }

    public VerificationResult run() throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript.toString());
        command.add("--blocked");
        command.add(blockedHashes.toString());
        command.add("--scan-root");
        command.add(scanRoot.toString());

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        int scanned = parseCount(output, "scanned");
        int matches = parseCount(output, "matches");
        boolean passed = exit == 0 && matches == 0;
        return new VerificationResult(passed, scanned, matches, exit, output);
    }

    private static int parseCount(String output, String key) {
        String needle = "\"" + key + "\"";
        int idx = output.indexOf(needle);
        if (idx < 0) {
            return -1;
        }
        int colon = output.indexOf(':', idx + needle.length());
        if (colon < 0) {
            return -1;
        }
        int i = colon + 1;
        while (i < output.length() && Character.isWhitespace(output.charAt(i))) {
            i++;
        }
        int start = i;
        while (i < output.length() && (Character.isDigit(output.charAt(i)) || output.charAt(i) == '-')) {
            i++;
        }
        if (start == i) {
            return -1;
        }
        return Integer.parseInt(output.substring(start, i));
    }

    public static final class VerificationResult {
        private final boolean passed;
        private final int entitiesScanned;
        private final int matches;
        private final int exitCode;
        private final String rawOutput;

        public VerificationResult(boolean passed, int entitiesScanned, int matches, int exitCode, String rawOutput) {
            this.passed = passed;
            this.entitiesScanned = entitiesScanned;
            this.matches = matches;
            this.exitCode = exitCode;
            this.rawOutput = rawOutput;
        }

        public boolean passed() {
            return passed;
        }

        public int entitiesScanned() {
            return entitiesScanned;
        }

        public int matches() {
            return matches;
        }

        public int exitCode() {
            return exitCode;
        }

        public String rawOutput() {
            return rawOutput;
        }
    }
}
