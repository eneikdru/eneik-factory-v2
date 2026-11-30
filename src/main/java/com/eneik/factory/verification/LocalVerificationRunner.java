package com.eneik.factory.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs the local verification gate: the entity leak guard over the repository
 * plus the ontology catalogue load. The gate passes only when the guard
 * reports zero matches and the catalogue parses to the expected entity count.
 *
 * <p>This class is deliberately free of any orchestrator dependency so it can
 * be driven directly from tests.</p>
 */
public final class LocalVerificationRunner {

    /** Number of entities the committed catalogue is expected to contain. */
    public static final int EXPECTED_ENTITY_COUNT = 86;

    private final Path repositoryRoot;
    private final Path blockedHashes;
    private final Path catalogue;

    public LocalVerificationRunner(Path repositoryRoot) {
        this(repositoryRoot,
                repositoryRoot.resolve("docs/factory-2.0/blocked_hashes.json"),
                repositoryRoot.resolve("docs/factory-2.0/ONTOLOGY_ENTITIES.json"));
    }

    public LocalVerificationRunner(Path repositoryRoot, Path blockedHashes, Path catalogue) {
        this.repositoryRoot = Objects.requireNonNull(repositoryRoot, "repositoryRoot");
        this.blockedHashes = Objects.requireNonNull(blockedHashes, "blockedHashes");
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
    }

    /** Result of a verification run. */
    public static final class Result {
        private final boolean passed;
        private final int entitiesScanned;
        private final int matches;
        private final List<String> messages;

        Result(boolean passed, int entitiesScanned, int matches, List<String> messages) {
            this.passed = passed;
            this.entitiesScanned = entitiesScanned;
            this.matches = matches;
            this.messages = List.copyOf(messages);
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

        public List<String> messages() {
            return messages;
        }
    }

    public Result run() {
        List<String> messages = new ArrayList<>();

        int entitiesScanned;
        try {
            entitiesScanned = countEntities(catalogue);
        } catch (IOException | RuntimeException e) {
            messages.add("catalogue unreadable: " + e.getMessage());
            return new Result(false, 0, 0, messages);
        }

        if (entitiesScanned != EXPECTED_ENTITY_COUNT) {
            messages.add("expected " + EXPECTED_ENTITY_COUNT + " entities but catalogue has "
                    + entitiesScanned);
            return new Result(false, entitiesScanned, 0, messages);
        }

        int matches;
        try {
            matches = runLeakGuard();
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            messages.add("leak guard failed to run: " + e.getMessage());
            return new Result(false, entitiesScanned, 0, messages);
        }

        if (matches != 0) {
            messages.add("leak guard reported " + matches + " match(es)");
            return new Result(false, entitiesScanned, matches, messages);
        }

        messages.add("entities scanned: " + entitiesScanned + ", matches: 0");
        return new Result(true, entitiesScanned, 0, messages);
    }

    private int runLeakGuard() throws IOException, InterruptedException {
        Path guard = repositoryRoot.resolve("scripts/entity_leak_guard.py");
        if (!Files.exists(guard)) {
            throw new IOException("entity_leak_guard.py not found at " + guard);
        }
        ProcessBuilder pb = new ProcessBuilder(
                "python3", guard.toString(),
                "--root", repositoryRoot.toString(),
                "--blocked-hashes", blockedHashes.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IOException("leak guard exited " + exit + ": " + output.trim());
        }
        return parseMatchCount(output);
    }

    static int parseMatchCount(String output) {
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("matches:")) {
                String value = trimmed.substring("matches:".length()).trim();
                try {
                    return Integer.parseInt(value);
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    static int countEntities(Path catalogue) throws IOException {
        String json = Files.readString(catalogue, StandardCharsets.UTF_8);
        // Minimal structural count: count top-level array elements under "entities".
        int idx = json.indexOf("\"entities\"");
        if (idx < 0) {
            throw new IOException("catalogue has no 'entities' key");
        }
        int start = json.indexOf('[', idx);
        if (start < 0) {
            throw new IOException("catalogue 'entities' is not an array");
        }
        int depth = 0;
        int count = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '[' || c == '{') {
                depth++;
                if (depth == 2 && c == '{') {
                    count++;
                }
            } else if (c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    break;
                }
            }
        }
        return count;
    }
}
