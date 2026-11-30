package com.eneik.factory.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Local verification runner: executes the entity leak guard as a hard blocking
 * gate over a repository tree. Mirrors scripts/audit_pr.py so the same gate can
 * be exercised from Java tests without shelling out to Python.
 *
 * <p>The runner never reports plaintext entity names. Findings carry only the
 * blocked hash and the offending file path.</p>
 */
public final class LocalVerificationRunner {

    private static final List<String> SKIP_DIRS =
            List.of(".git", "node_modules", "target", "build", ".eneik", "__pycache__");

    private final Path root;
    private final List<String> blockedHashes;

    public LocalVerificationRunner(Path root, List<String> blockedHashes) {
        this.root = root;
        this.blockedHashes = new ArrayList<>();
        for (String hash : blockedHashes) {
            if (hash != null && !hash.isBlank()) {
                this.blockedHashes.add(hash.trim().toLowerCase(Locale.ROOT));
            }
        }
    }

    public VerificationResult run() throws IOException {
        List<LeakFinding> findings = new ArrayList<>();
        if (!blockedHashes.isEmpty()) {
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path file : (Iterable<Path>) walk.sorted()::iterator) {
                    if (!Files.isRegularFile(file) || isSkipped(file)) {
                        continue;
                    }
                    String text;
                    try {
                        text = Files.readString(file, StandardCharsets.UTF_8)
                                .toLowerCase(Locale.ROOT);
                    } catch (IOException unreadable) {
                        continue;
                    }
                    for (String hash : blockedHashes) {
                        if (text.contains(hash)) {
                            findings.add(new LeakFinding(hash, root.relativize(file).toString()));
                        }
                    }
                }
            }
        }
        return new VerificationResult(findings);
    }

    private boolean isSkipped(Path file) {
        Path relative = root.relativize(file);
        for (Path part : relative) {
            if (SKIP_DIRS.contains(part.toString())) {
                return true;
            }
        }
        return false;
    }

    /** Result of a verification run. {@code passed()} is true only when no leak was found. */
    public static final class VerificationResult {
        private final List<LeakFinding> findings;

        VerificationResult(List<LeakFinding> findings) {
            this.findings = List.copyOf(findings);
        }

        public boolean passed() {
            return findings.isEmpty();
        }

        public int exitCode() {
            return findings.isEmpty() ? 0 : 1;
        }

        public List<LeakFinding> findings() {
            return findings;
        }
    }

    /** A single leak: only the blocked hash and the file path, never plaintext. */
    public static final class LeakFinding {
        private final String hash;
        private final String path;

        LeakFinding(String hash, String path) {
            this.hash = hash;
            this.path = path;
        }

        public String hash() {
            return hash;
        }

        public String path() {
            return path;
        }
    }
}
